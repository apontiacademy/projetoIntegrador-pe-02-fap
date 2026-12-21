package br.com.teraploy.api;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "teraploy.bootstrap", havingValue = "true")
class Bootstrap implements ApplicationRunner {
    private final Db db;
    private final PasswordEncoder encoder;
    private final Environment environment;

    Bootstrap(Db db, PasswordEncoder encoder, Environment environment) {
        this.db = db;
        this.encoder = encoder;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        String email = AuthService.email(environment.getProperty("BOOTSTRAP_ADMIN_EMAIL", ""));
        String password = environment.getProperty("BOOTSTRAP_ADMIN_PASSWORD", "");
        if (email.length() > 254
                || !email.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")
                || password.length() < 12
                || password.length() > 128) {
            throw new IllegalArgumentException(
                    "Informe BOOTSTRAP_ADMIN_EMAIL e senha inicial de 12 a 128 caracteres.");
        }
        String encoded = encoder.encode(password);
        boolean created =
                db.write(
                        () -> {
                            if (db.update(
                                            "insert into installation(id) values ('initial-admin')"
                                                    + " on conflict do nothing")
                                    == 0) return false;
                            if (db.one("select id from app_user limit 1") != null)
                                throw new IllegalStateException("A base já contém contas.");
                            String uid = Api.newId();
                            db.update(
                                    "insert into app_user(id,email,password_hash,admin) values"
                                            + " (?,?,?,true)",
                                    uid,
                                    email,
                                    encoded);
                            db.audit("bootstrap", uid, null, uid, "ADMIN_BOOTSTRAPPED", "SUCCESS");
                            return true;
                        });
        System.out.println(
                created
                        ? "ADMIN inicial criado. Configure TOTP no primeiro acesso."
                        : "Bootstrap já executado.");
    }
}
