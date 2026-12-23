package africa.finishers.catalogue.infrastructure;

import africa.finishers.catalogue.application.CatalogueAdmin;
import africa.finishers.identity.application.AuthProblem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Re-encoded product photos, kept in the database and named only by their SHA-256. */
@Component
public class JdbcProductPhotos implements CatalogueAdmin.Images {
    private final JdbcTemplate jdbc;
    public JdbcProductPhotos(JdbcTemplate jdbc){this.jdbc=jdbc;}
    private static String valid(String sha){if(sha==null||!sha.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid photo identity");return sha;}
    @Override public void store(String sha,byte[] jpeg){
        jdbc.update("INSERT INTO app.product_photo_files(sha256,jpeg) VALUES(?,?) ON CONFLICT(sha256) DO NOTHING",valid(sha),jpeg);
    }
    @Override public byte[] read(String sha){
        return jdbc.query("SELECT jpeg FROM app.product_photo_files WHERE sha256=?",(row,number)->row.getBytes(1),valid(sha))
                .stream().findFirst().orElseThrow(()->new AuthProblem(404,"The stored photo is missing. Upload it again."));
    }
}
