package br.com.teraploy.api;

import java.util.Map;
import java.util.function.Supplier;

public interface RuntimeAdapter {
    record Repository(String installationId, String fullName, String image) {}

    record Request(
            String operationId,
            String projectId,
            String type,
            int configRevision,
            int repositoryId,
            String workflowFile,
            String branch,
            int internalPort,
            Integer externalPort,
            String healthPath,
            String sourceDigest,
            Repository repository) {}

    sealed interface Evidence permits Published, Removed, NoChange, Stopped, Unknown, Pending {}

    record Published(String digest, String sha, String tag) implements Evidence {}

    record Removed() implements Evidence {}

    record NoChange(String code) implements Evidence {}

    record Stopped() implements Evidence {}

    record Unknown() implements Evidence {}

    Evidence execute(
            Request request,
            Runnable authorize,
            Runnable renewLease,
            Supplier<Map<String, String>> environment);

    record Pending(int seconds) implements Evidence {}

    default Evidence resume(
            Request request,
            Runnable authorize,
            Runnable renew,
            Supplier<Map<String, String>> env) {
        return inspect(request);
    }

    Evidence inspect(Request request);
}
