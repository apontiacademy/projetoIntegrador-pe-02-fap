#!/usr/bin/env python3
"""Protocolo JSON em stdin do SSH. Nenhum argumento do usuário é interpretado pelo shell."""
import fcntl
import json
import os
import pathlib
import re
import selectors
import stat
import subprocess
import sys
import tempfile
import time
import http.client
import uuid

os.umask(0o077)
request = json.load(sys.stdin)
if not isinstance(request, dict) or request.get("action") not in ("publish_checked", "inspect", "delete", "logs_checked"):
    sys.exit("Ação do executor inválida.")
project = str(uuid.UUID(request["project"]))
operation = str(uuid.UUID(request["operation"]))
name = "teraploy-" + project
root = pathlib.Path.home() / ".teraploy" / project
root.mkdir(parents=True, exist_ok=True, mode=0o700)
lock = (root / "lock").open("a")
journal = root / operation
generation_file = root / "generation.json"
candidate = "candidate-" + operation
previous = name + "-previous"
staged = pathlib.Path(os.environ.get("TERAPLOY_STAGING_DIR", "/srv/teraploy-sftp/incoming")) / f"{project}-{operation}.env"
max_env_bytes = 1024 * 1024


def docker(*args):
    return subprocess.run(["/usr/local/bin/docker", *args], check=True,
                          stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                          text=True, timeout=45).stdout.strip()


def write_atomic(path, value):
    temp = path.with_suffix(".tmp")
    temp.write_text(value)
    temp.replace(path)


def record(status, **evidence):
    result = json.dumps(dict(operation=operation, status=status, **evidence))
    write_atomic(journal, result)
    print(result)


def claim_generation():
    generation = request.get("generation")
    if type(generation) is not int or not 1 <= generation <= 2**63 - 1:
        sys.exit("Geração inválida.")
    if generation_file.exists():
        previous_claim = json.loads(generation_file.read_text())
        if (generation < previous_claim["generation"]
                or (generation == previous_claim["generation"] and operation != previous_claim["operation"])):
            print(json.dumps(dict(operation=operation, status="failed", errorCode="STALE_GENERATION")))
            return False
    write_atomic(generation_file, json.dumps(dict(generation=generation, operation=operation)))
    return True


def logs():
    tail = request.get("tail")
    container = request.get("container")
    keys = request.get("redactKeys")
    if type(tail) is not int or tail not in (100, 200, 500) or not isinstance(container, str) or not re.fullmatch("[0-9a-f]{64}", container):
        sys.exit("Consulta de logs inválida.")
    if not isinstance(keys, list) or len(keys) > 40 or any(
            not isinstance(key, str) or not re.fullmatch("[A-Z_][A-Z_0-9]{0,63}", key) for key in keys):
        sys.exit("Variáveis de logs inválidas.")
    receipt = json.loads(journal.read_text()) if journal.exists() else {}
    if receipt.get("status") != "published" or receipt.get("container") != container:
        sys.exit("Contêiner ativo não corresponde ao recibo.")
    actual = json.loads(docker("inspect", "--type", "container", container))[0]
    if actual["Id"] != container or actual["Name"] != "/" + name:
        sys.exit("Contêiner ativo não corresponde ao recibo.")
    if actual["State"]["Running"] is False:
        print(json.dumps(dict(operation=operation, status="stopped")))
        return
    if actual["State"]["Running"] is not True:
        sys.exit("Estado do contêiner indisponível.")
    protected = set()
    for item in actual["Config"]["Env"] or []:
        key, _, value = item.partition("=")
        if value and (key in keys or re.search(r"PASSWORD|TOKEN|SECRET|SENTINEL|API_KEY", key, re.I)):
            protected.add(value.encode("utf-8"))
    limit = 16384
    read_limit = limit + max(map(len, protected), default=1)
    output = bytearray()
    deadline = time.monotonic() + 10
    with subprocess.Popen(["/usr/local/bin/docker", "logs", "--tail", str(tail), container],
                          stdout=subprocess.PIPE, stderr=subprocess.STDOUT) as process:
        try:
            with selectors.DefaultSelector() as selector:
                selector.register(process.stdout, selectors.EVENT_READ)
                while len(output) < read_limit:
                    remaining = deadline - time.monotonic()
                    if remaining <= 0 or not selector.select(remaining):
                        raise TimeoutError()
                    chunk = os.read(process.stdout.fileno(), min(4096, read_limit - len(output)))
                    if not chunk:
                        break
                    output.extend(chunk)
            truncated = len(output) > limit
            if not truncated and process.wait(timeout=max(0, deadline - time.monotonic())) != 0:
                sys.exit("Consulta de logs indisponível.")
        finally:
            if process.poll() is None:
                process.kill()
    redacted = output[:limit]
    if protected:
        pattern = b"|".join(re.escape(value) for value in sorted(protected, key=len, reverse=True))
        redacted = bytearray()
        start = 0
        for match in re.finditer(pattern, output):
            if match.start() >= limit:
                break
            redacted.extend(output[start:match.start()])
            redacted.extend(b"[REDACTED]")
            start = match.end()
        redacted.extend(output[start:limit])
    text = redacted.decode("utf-8", errors="replace")
    text = "".join(c for c in text if c in "\n\t" or (c.isprintable() and c != "\x1b"))
    sanitized = text.encode("utf-8")
    truncated = truncated or len(sanitized) > limit
    print(json.dumps(dict(operation=operation, status="logs",
                          text=sanitized[:limit].decode("utf-8", errors="ignore"), truncated=truncated),
                     ensure_ascii=False))


def exists(container):
    return container in docker("ps", "-a", "--format", "{{.Names}}").splitlines()


def healthy(container, internal, path, sha):
    address = docker("port", container, str(internal)+"/tcp").splitlines()[0]
    port = int(address.rsplit(":", 1)[1])
    for _ in range(15):
        try:
            conn = http.client.HTTPConnection("vps-dind", port, timeout=1)
            conn.request("GET", path)
            with conn.getresponse() as resp:
                body = json.loads(resp.read(4096))
                if resp.status == 200 and body.get("status") == "ok" and body.get("version") == sha:
                    return True
        except (OSError, ValueError, AttributeError, http.client.HTTPException):
            pass
        finally:
            conn.close()
        time.sleep(1)
    return False


def consume_env():
    fd = os.open(staged, os.O_RDONLY | os.O_NOFOLLOW | os.O_NONBLOCK)
    try:
        with os.fdopen(fd, "rb") as source:
            info = os.fstat(source.fileno())
            if (not stat.S_ISREG(info.st_mode) or info.st_nlink != 1
                    or info.st_uid != os.geteuid()
                    or stat.S_IMODE(info.st_mode) != 0o600 or info.st_size > max_env_bytes):
                raise ValueError("Staging inválido")
            payload = source.read(max_env_bytes + 1)
        text = payload.decode("utf-8")
        if len(payload) > max_env_bytes or "\r" in text or "\0" in text or (text and not text.endswith("\n")):
            raise ValueError("Conteúdo de staging inválido")
        keys = set()
        for line in text.split("\n")[:-1]:
            key, separator, _ = line.partition("=")
            if not separator or key in keys or not re.fullmatch("[A-Z_][A-Z_0-9]{0,63}", key):
                raise ValueError("Variável de staging inválida")
            keys.add(key)
        return payload
    finally:
        staged.unlink(missing_ok=True)


def restore_previous(fallback, image):
    if fallback:
        container, sha, digest, internal, health = (
            fallback.get(key) for key in ("containerId", "sha", "digest", "internalPort", "health")
        )
        if (docker("inspect", "--format", "{{.Id}}", previous) == container
                and docker("inspect", "--format", "{{.Config.Image}}", previous) == image + "@" + digest):
            docker("rename", previous, name)
            docker("start", name)
            if healthy(name, internal, health, sha):
                return True
            docker("rm", "-f", name)
            return False
    docker("rm", previous)
    return False


def publish():
    payload = consume_env()
    image, tag, digest, sha = (request[k] for k in ("image", "tag", "digest", "sha"))
    internal, external = int(request["internal"]), int(request["external"])
    path = request["health"]
    if not (re.fullmatch(r"ghcr\.io/[a-z0-9_-]+/[a-z0-9_.-]+", image)
            and re.fullmatch("run-[0-9]+-[0-9]+", tag)
            and re.fullmatch("sha256:[0-9a-f]{64}", digest)
            and re.fullmatch("[0-9a-f]{40}", sha)
            and re.fullmatch(r"/[a-zA-Z0-9_/-]*", path)
            and 4000 <= external <= 4020 and 1 <= internal <= 65535):
        raise ValueError()
    ref = image + "@" + digest
    docker("pull", image + ":" + tag)
    info = json.loads(docker("image", "inspect", image + ":" + tag))[0]
    if ref not in info["RepoDigests"] or info["Config"]["Labels"].get("org.opencontainers.image.revision") != sha:
        raise ValueError()
    with tempfile.NamedTemporaryFile(dir=root) as env:
        env.write(payload)
        env.flush()
        def start(target, port):
            return docker("run", "-d", "--name", target, "--env-file", env.name,
                          "--memory=256m", "--cpus=0.5", "--pids-limit=128",
                          "--security-opt=no-new-privileges:true", "--cap-drop=ALL",
                          "-p", port, ref)
        start(candidate, str(internal))
        try:
            if not healthy(candidate, internal, path, sha):
                raise ValueError()
        finally:
            docker("rm", "-f", candidate)
        if exists(previous):
            raise RuntimeError("Reconciliar versão anterior")
        had_old = exists(name)
        if had_old:
            docker("rename", name, previous)
            docker("stop", "-t", "5", previous)
        try:
            cid = start(name, str(external) + ":" + str(internal))
            if not healthy(name, internal, path, sha):
                raise ValueError()
        except Exception:
            if exists(name):
                docker("rm", "-f", name)
            if had_old and restore_previous(request.get("fallback"), image):
                record("failed")
            else:
                record("stopped")
            return
        record("published", sha=sha, digest=digest, tag=tag, container=cid)
        if had_old:
            docker("rm", previous)


with lock:
    fcntl.flock(lock, fcntl.LOCK_EX)
    if request["action"] == "logs_checked":
        logs()
    elif request["action"] in ("publish_checked", "delete") and not claim_generation():
        if request["action"] == "publish_checked":
            staged.unlink(missing_ok=True)
    elif journal.exists():
        if request["action"] == "publish_checked":
            staged.unlink(missing_ok=True)
        print(journal.read_text())
    elif request["action"] == "inspect":
        print("{}")
    elif request["action"] == "delete":
        if exists(name):
            docker("rm", "-f", name)
        if not exists(name) and not exists(previous):
            record("removed")
    elif request["action"] == "publish_checked":
        try:
            publish()
        except (ValueError, KeyError, TypeError, FileNotFoundError, subprocess.CalledProcessError):
            if not journal.exists() and not exists(previous):
                record("failed")
