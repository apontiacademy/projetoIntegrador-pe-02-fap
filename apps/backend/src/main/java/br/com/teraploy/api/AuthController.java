package br.com.teraploy.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.*;

@Tag(name = "Autenticação", description = "Fluxos de contexto CSRF, login, MFA, convites, perfil e logout.")
@RestController
@RequestMapping(Api.PREFIX + "/auth")
class AuthController {
    @Schema(name = "AuthCredential", description = "Credenciais de acesso por e-mail e senha.")
    record Credential(
            @Schema(description = "E-mail corporativo do usuário.", example = "dev@teraploy.local")
                    @NotBlank @Email @Size(max = 254) String email,
            @Schema(description = "Senha da conta.", format = "password")
                    @NotEmpty @Size(max = 128) String password) {}

    @Schema(name = "MfaChallenge", description = "Token do desafio de MFA retornado após o login.")
    record Challenge(
            @Schema(description = "Token opaco do desafio MFA.")
                    @NotNull @Pattern(regexp = Crypto.TOKEN_PATTERN) String challenge) {}

    @Schema(name = "MfaCode", description = "Desafio e código TOTP (6 dígitos) ou código de recuperação.")
    record Code(
            @Schema(description = "Token opaco do desafio MFA.")
                    @NotNull @Pattern(regexp = Crypto.TOKEN_PATTERN) String challenge,
            @Schema(description = "Código TOTP de 6 dígitos ou código de recuperação.", example = "123456")
                    @NotNull @Pattern(regexp = "[0-9]{6}|" + Crypto.TOKEN_PATTERN) String code) {}

    @Schema(name = "MfaEmailCode", description = "Desafio e código numérico de 6 dígitos enviado por e-mail.")
    record EmailCode(
            @Schema(description = "Token opaco do desafio MFA.")
                    @NotNull @Pattern(regexp = Crypto.TOKEN_PATTERN) String challenge,
            @Schema(description = "Código de verificação de 6 dígitos recebido por e-mail.", example = "123456")
                    @NotNull @Pattern(regexp = "[0-9]{6}") String code) {}

    @Schema(name = "InvitationAccept", description = "Dados para aceitar um convite e definir a senha inicial.")
    record Enroll(
            @Schema(description = "Token do convite.")
                    @NotNull @Pattern(regexp = Crypto.TOKEN_PATTERN) String token,
            @Schema(description = "Nova senha (mínimo 12 caracteres).", format = "password")
                    @NotNull @Size(min = 12, max = 128) String password,
            @Schema(description = "E-mail opcional para validação do convite.", example = "novo@teraploy.local")
                    @Email @Size(max = 254) String email) {}

    @Schema(name = "PasswordResetConfirm", description = "Confirmação de redefinição de senha com token.")
    record Reset(
            @Schema(description = "Token de redefinição emitido pelo administrador.")
                    @NotNull @Pattern(regexp = Crypto.TOKEN_PATTERN) String token,
            @Schema(description = "Nova senha (mínimo 12 caracteres).", format = "password")
                    @NotNull @Size(min = 12, max = 128) String password) {}

    private static final Duration AGE = Duration.ofHours(8);
    private final AuthService auth;
    private final SecuritySupport security;
    private final TeamsService teams;

    @org.springframework.beans.factory.annotation.Value("${teraploy.worker.enabled:false}")
    private boolean workerEnabled;

    AuthController(AuthService auth, SecuritySupport security, TeamsService teams) {
        this.auth = auth;
        this.security = security;
        this.teams = teams;
    }

    @Operation(
            summary = "Obter contexto CSRF",
            description = "Emite o cookie de contexto e retorna o token CSRF para chamadas de escrita.")
    @SecurityRequirements
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Token CSRF gerado com sucesso."),
        @ApiResponse(responseCode = "429", description = "Limite de requisições excedido.")
    })
    @GetMapping("/context")
    Map<String, String> context(HttpServletRequest req, HttpServletResponse res) {
        security.rate("context:" + req.getRemoteAddr(), 300);
        String nonce = security.cookie(req, security.contextCookie());
        if (nonce.isEmpty()) nonce = Crypto.token();
        security.writeCookie(res, security.contextCookie(), nonce, AGE);
        return Map.of("csrfToken", security.csrf(req, nonce));
    }

    @Operation(
            summary = "Iniciar login com e-mail e senha",
            description = "Valida as credenciais e retorna o desafio de segundo fator (MFA).")
    @SecurityRequirements
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Credenciais aceitas; desafio MFA iniciado."),
        @ApiResponse(responseCode = "400", description = "Dados de entrada inválidos."),
        @ApiResponse(responseCode = "401", description = "Credenciais inválidas."),
        @ApiResponse(responseCode = "403", description = "Origem ou token CSRF inválido.")
    })
    @PostMapping("/login")
    Map<String, Object> login(
            @RequestBody @Valid Credential input, HttpServletRequest req, HttpServletResponse res) {
        return writeLogin(res, auth.login(req, input.email(), input.password()));
    }

    Map<String, Object> writeLogin(HttpServletResponse res, AuthService.Login result) {
        security.writeCookie(res, security.contextCookie(), "", Duration.ZERO);
        security.writeCookie(res, security.sessionCookie(), "", Duration.ZERO);
        return Map.of(
                "step", "mfa",
                "challenge", result.challenge(),
                "setupRequired", result.setupRequired(),
                "emailAvailable", result.emailAvailable());
    }

    @Operation(summary = "Gerar URI de cadastro TOTP", description = "Inicia a configuração do autenticador TOTP para o desafio informado.")
    @SecurityRequirements
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "URI otpauth gerada."),
        @ApiResponse(responseCode = "401", description = "Desafio inválido ou expirado.")
    })
    @PostMapping("/mfa/setup")
    Map<String, String> setup(@RequestBody @Valid Challenge input, HttpServletRequest req) {
        security.rate("mfa-setup:" + req.getRemoteAddr(), 30);
        return Map.of("otpauthUri", auth.setup(input.challenge()));
    }

    @Operation(summary = "Confirmar cadastro de MFA", description = "Valida o primeiro código TOTP, ativa a sessão e retorna códigos de recuperação.")
    @SecurityRequirements
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "MFA confirmado e sessão autenticada."),
        @ApiResponse(responseCode = "401", description = "Desafio ou código inválido.")
    })
    @PostMapping("/mfa/confirm")
    Map<String, Object> confirm(
            @RequestBody @Valid Code input, HttpServletRequest req, HttpServletResponse res) {
        return finish(input, req, res, true);
    }

    @Operation(summary = "Verificar código MFA", description = "Valida um código TOTP ou de recuperação e cria o cookie de sessão.")
    @SecurityRequirements
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Sessão autenticada."),
        @ApiResponse(responseCode = "401", description = "Desafio ou código inválido.")
    })
    @PostMapping("/mfa/verify")
    Map<String, Object> verify(
            @RequestBody @Valid Code input, HttpServletRequest req, HttpServletResponse res) {
        return finish(input, req, res, false);
    }

    @Operation(summary = "Enviar código MFA por e-mail", description = "Envia um código de uso único para o e-mail verificado da conta.")
    @SecurityRequirements
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Código enviado."),
        @ApiResponse(responseCode = "403", description = "MFA por e-mail indisponível para esta conta.")
    })
    @PostMapping("/mfa/email/send")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void sendEmail(@RequestBody @Valid Challenge input, HttpServletRequest req) {
        security.rate("mfa-email-send-ip:" + req.getRemoteAddr(), 20);
        auth.sendEmailCode(input.challenge());
    }

    @Operation(summary = "Verificar código MFA por e-mail", description = "Valida o código recebido por e-mail e conclui a autenticação.")
    @SecurityRequirements
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Sessão autenticada."),
        @ApiResponse(responseCode = "401", description = "Desafio ou código inválido.")
    })
    @PostMapping("/mfa/email/verify")
    Map<String, Object> verifyEmail(
            @RequestBody @Valid EmailCode input, HttpServletRequest req, HttpServletResponse res) {
        security.rate("mfa-verify:" + req.getRemoteAddr(), 40);
        return writeCompletedMfa(res, auth.verifyEmailCode(req, input.challenge(), input.code()));
    }

    private Map<String, Object> finish(
            Code input, HttpServletRequest req, HttpServletResponse res, boolean enroll) {
        security.rate("mfa-verify:" + req.getRemoteAddr(), 40);
        return writeCompletedMfa(res, auth.verify(req, input.challenge(), input.code(), enroll));
    }

    private Map<String, Object> writeCompletedMfa(
            HttpServletResponse res, AuthService.Verified result) {
        security.writeCookie(res, security.contextCookie(), "", Duration.ZERO);
        security.writeCookie(res, security.sessionCookie(), result.session(), AGE);
        return !result.recoveryCodes().isEmpty()
                ? Map.of("step", "authenticated", "recoveryCodes", result.recoveryCodes())
                : Map.of("step", "authenticated");
    }

    @Operation(summary = "Aceitar convite", description = "Ativa uma conta a partir do token de convite e define a senha inicial.")
    @SecurityRequirements
    @ApiResponses({
        @ApiResponse(responseCode = "201", description = "Convite aceito e usuário ativado."),
        @ApiResponse(responseCode = "400", description = "Dados inválidos."),
        @ApiResponse(responseCode = "404", description = "Convite inválido ou expirado.")
    })
    @PostMapping("/invitations/accept")
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, String> accept(@RequestBody @Valid Enroll input, HttpServletRequest req) {
        return auth.accept(req, input.token(), input.password(), input.email());
    }

    @Operation(summary = "Confirmar redefinição de senha", description = "Atualiza a senha utilizando o token de redefinição e revoga sessões anteriores.")
    @SecurityRequirements
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Senha redefinida com sucesso."),
        @ApiResponse(responseCode = "400", description = "Dados inválidos."),
        @ApiResponse(responseCode = "404", description = "Token inválido ou expirado.")
    })
    @PostMapping("/password-reset/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reset(@RequestBody @Valid Reset input, HttpServletRequest req) {
        auth.reset(req, input.token(), input.password());
    }

    @Operation(summary = "Consultar perfil autenticado", description = "Retorna identidade, equipes, permissões do usuário logado e status do worker.")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Perfil retornado com sucesso."),
        @ApiResponse(responseCode = "401", description = "Sessão inválida ou expirada.")
    })
    @GetMapping("/me")
    Map<String, Object> me(HttpServletRequest req) {
        var profile = new java.util.LinkedHashMap<>(teams.me(security.actor(req)));
        profile.put("workerEnabled", workerEnabled);
        return profile;
    }

    @Operation(summary = "Encerrar sessão", description = "Revoga a sessão atual e remove os cookies de autenticação e contexto.")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Logout concluído."),
        @ApiResponse(responseCode = "401", description = "Sessão inválida ou expirada."),
        @ApiResponse(responseCode = "403", description = "Origem ou token CSRF inválido.")
    })
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest req, HttpServletResponse res) {
        auth.logout(req);
        security.writeCookie(res, security.sessionCookie(), "", Duration.ZERO);
        security.writeCookie(res, security.contextCookie(), "", Duration.ZERO);
    }
}
