package br.com.teraploy.api;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class OpenApiConfig {
    static final String SESSION_COOKIE = "sessionCookie";
    static final String LOCAL_SESSION_COOKIE = "localSessionCookie";

    @Bean
    OpenAPI teraployOpenApi() {
        return new OpenAPI()
                .info(
                        new Info()
                                .title("Teraploy API")
                                .version("0.1.0")
                                .description(
                                        "API REST da plataforma Teraploy (IDP). A autenticação usa"
                                            + " cookie de sessão HttpOnly (`__Host-teraploy_session`"
                                            + " em HTTPS ou `teraploy_session` em HTTP local), com"
                                            + " cabeçalho `X-CSRF-Token` e `Origin` nas operações"
                                            + " de escrita."))
                .addSecurityItem(new SecurityRequirement().addList(SESSION_COOKIE))
                .addSecurityItem(new SecurityRequirement().addList(LOCAL_SESSION_COOKIE))
                .components(
                        new Components()
                                .addSecuritySchemes(
                                        SESSION_COOKIE,
                                        new SecurityScheme()
                                                .type(SecurityScheme.Type.APIKEY)
                                                .in(SecurityScheme.In.COOKIE)
                                                .name("__Host-teraploy_session")
                                                .description(
                                                        "Cookie de sessão utilizado em ambientes"
                                                                + " HTTPS."))
                                .addSecuritySchemes(
                                        LOCAL_SESSION_COOKIE,
                                        new SecurityScheme()
                                                .type(SecurityScheme.Type.APIKEY)
                                                .in(SecurityScheme.In.COOKIE)
                                                .name("teraploy_session")
                                                .description(
                                                        "Cookie de sessão utilizado em"
                                                                + " desenvolvimento local"
                                                                + " (LOCAL_HTTP=true).")));
    }
}
