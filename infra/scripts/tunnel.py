#!/usr/bin/env python3
"""Abre um túnel público SOMENTE para o webhook do GitHub. Requer o cloudflared.

Uso (na raiz do projeto, com o backend rodando na porta 8080):  python infra/scripts/tunnel.py
"""
import http.server
import os
import pathlib
import re
import signal
import subprocess
import threading
import time
import urllib.error
import urllib.request

BACKEND = os.environ.get("BACKEND_URL", "http://localhost:8080")
URL_FILE = pathlib.Path(__file__).resolve().parent.parent / ".public-url"
PATH = "/api/webhooks/github"
PROPAGATION_SECONDS = 120
HEADERS = ("content-type", "x-github-event", "x-hub-signature-256")


class Proxy(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        if self.path != PATH:
            return self.send_error(404)
        body = self.rfile.read(int(self.headers.get("Content-Length", 0)))
        headers = {k: v for k, v in self.headers.items() if k.lower() in HEADERS}
        try:
            request = urllib.request.Request(BACKEND + PATH, body, headers)
            status = urllib.request.urlopen(request, timeout=180).status
        except urllib.error.HTTPError as error:
            status = error.code
        except OSError:
            status = 502
        self.send_response(status)
        self.end_headers()


def announce(url):
    # O endereço demora a aparecer no DNS, e um webhook enviado antes disso se perde.
    # Consultar para conferir piora: a resposta "não existe" fica guardada em cache.
    time.sleep(PROPAGATION_SECONDS)
    URL_FILE.write_text(url)
    print(f"Túnel pronto em {url}. Deixe este terminal aberto; Ctrl+C encerra.", flush=True)


def stop(*_):
    raise KeyboardInterrupt


def main():
    # Uma URL deixada por uma execução anterior já não funciona.
    URL_FILE.unlink(missing_ok=True)
    # Fechar o terminal também precisa apagar o arquivo, não só o Ctrl+C.
    for name in ("SIGTERM", "SIGHUP"):  # SIGHUP não existe no Windows
        if hasattr(signal, name):
            signal.signal(getattr(signal, name), stop)
    server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Proxy)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    tunnel = subprocess.Popen(
        ["cloudflared", "tunnel", "--no-autoupdate", "--url", f"http://127.0.0.1:{server.server_port}"],
        stderr=subprocess.PIPE, text=True)
    try:
        for line in tunnel.stderr:
            found = re.search(r"https://[a-z0-9-]+\.trycloudflare\.com", line)
            if found:
                print("Aguardando o túnel ficar disponível (2 minutos)...", flush=True)
                threading.Thread(target=announce, args=(found.group(),), daemon=True).start()
    except KeyboardInterrupt:
        pass
    finally:
        tunnel.terminate()
        URL_FILE.unlink(missing_ok=True)


if __name__ == "__main__":
    main()
