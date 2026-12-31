package africa.finishers;

import africa.finishers.devtools.OwnerSetup;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import java.time.Clock;

@SpringBootApplication
@ConfigurationPropertiesScan
public class FinishersApplication {
    public static void main(String[] args) throws Exception {
        String tool=args.length==1?args[0]:"";
        if(java.util.List.of("--setup-owner","--setup-production-owner","--reset-owner-password","--reset-production-owner-password","--reset-owner-authenticator","--reset-production-owner-authenticator").contains(tool)){
            try{
                switch(tool){
                    case "--setup-owner"->OwnerSetup.main(new String[0]);
                    case "--setup-production-owner"->OwnerSetup.hostedMain();
                    case "--reset-owner-authenticator","--reset-production-owner-authenticator"->OwnerSetup.resetAuthenticatorMain(tool.equals("--reset-production-owner-authenticator"));
                    default->OwnerSetup.resetMain(tool.equals("--reset-production-owner-password"));
                }
            }catch(IllegalArgumentException|IllegalStateException problem){stop(problem.getMessage());}
            catch(java.sql.SQLException|org.flywaydb.core.api.FlywayException problem){stop("The database could not be used. "+problem.getMessage());}
            return;
        }
        SpringApplication.run(FinishersApplication.class, args);
    }

    private static void stop(String message){System.err.println(System.lineSeparator()+message);System.exit(1);}

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
