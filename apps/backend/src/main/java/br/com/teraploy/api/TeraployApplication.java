package br.com.teraploy.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class TeraployApplication {
    public static void main(String[] args) {
        var context = SpringApplication.run(TeraployApplication.class, args);
        if (context.getEnvironment().getProperty("teraploy.bootstrap", Boolean.class, false))
            context.close();
    }
}
