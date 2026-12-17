package br.com.terabits.backend_terabits.security;

import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

@Component
public class InputSanitizer {

    private static final Pattern SLUG_PATTERN = Pattern.compile("^[a-z0-9](?:[a-z0-9-]{0,58}[a-z0-9])?$");
    private static final Pattern GIT_REF_PATTERN = Pattern.compile("^[a-zA-Z0-9._/-]{1,100}$");
    private static final Pattern IMAGE_TAG_PATTERN = Pattern.compile("^[a-zA-Z0-9._:/-]{1,255}$");
    private static final Pattern ENV_KEY_PATTERN = Pattern.compile("^[a-zA-Z_][a-zA-Z0-9_]{0,254}$");

    private static final Pattern WORKFLOW_PATTERN = Pattern.compile("^[a-zA-Z0-9_-][a-zA-Z0-9._-]{0,95}\\.ya?ml$");
    private static final Pattern GITHUB_NAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_.-]{1,100}$");

    public String sanitizeWorkflowFile(String file) {
        if (file == null || !WORKFLOW_PATTERN.matcher(file).matches()) {
            throw new IllegalArgumentException("Arquivo de workflow inválido: informe algo como deployment.yml.");
        }
        return file;
    }

    public String sanitizeRepoPart(String part) {
        if (part == null || part.equals(".") || part.equals("..") || !GITHUB_NAME_PATTERN.matcher(part).matches()) {
            throw new IllegalArgumentException("Repositório inválido.");
        }
        return part;
    }

    public String sanitizeSlug(String slug) {
        if (slug == null || !SLUG_PATTERN.matcher(slug).matches()) {
            throw new IllegalArgumentException("Slug inválido: deve conter apenas letras minúsculas, números e hífens (sem iniciar ou terminar com hífen).");
        }
        return slug;
    }

    public String sanitizeGitRef(String gitRef) {
        if (gitRef == null || gitRef.contains("..") || !GIT_REF_PATTERN.matcher(gitRef).matches()) {
            throw new IllegalArgumentException("Referência Git inválida.");
        }
        return gitRef;
    }

    public String sanitizeImageTag(String imageTag) {
        if (imageTag == null || imageTag.contains("..") || !IMAGE_TAG_PATTERN.matcher(imageTag).matches()) {
            throw new IllegalArgumentException("Tag de imagem Docker inválida.");
        }
        return imageTag;
    }

    public String sanitizeEnvKey(String key) {
        if (key == null || !ENV_KEY_PATTERN.matcher(key).matches()) {
            throw new IllegalArgumentException("Nome de variável de ambiente inválido: use apenas letras, números e underscore.");
        }
        return key;
    }
}