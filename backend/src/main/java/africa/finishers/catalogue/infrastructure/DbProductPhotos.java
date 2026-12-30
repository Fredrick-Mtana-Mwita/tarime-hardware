package africa.finishers.catalogue.infrastructure;

import africa.finishers.catalogue.application.CatalogueAdmin;
import africa.finishers.identity.application.AuthProblem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.util.List;

/**
 * Re-encoded product photos, kept in PostgreSQL and named only by their SHA-256. Hosting that wipes the
 * local disk on restart must not lose photos, so nothing is ever written to the file system.
 */
@Component
public class DbProductPhotos implements CatalogueAdmin.Images {
    private final JdbcTemplate jdbc;
    public DbProductPhotos(JdbcTemplate jdbc){this.jdbc=jdbc;}
    private static String valid(String sha){if(sha==null||!sha.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid photo identity");return sha;}
    /** The hash is of the content, so an existing row already holds exactly these bytes. */
    @Override public void store(String sha,byte[] jpeg){
        if(jpeg==null||jpeg.length==0)throw new IllegalArgumentException("Empty photo");
        jdbc.update("INSERT INTO app.product_photo_files(sha,content,byte_size) VALUES(?,?,?) ON CONFLICT (sha) DO NOTHING",valid(sha),jpeg,jpeg.length);
    }
    @Override public byte[] read(String sha){
        List<byte[]> found=jdbc.query("SELECT content FROM app.product_photo_files WHERE sha=?",(r,n)->r.getBytes(1),valid(sha));
        if(found.isEmpty())throw new AuthProblem(404,"The stored photo is missing. Upload it again.");
        return found.getFirst();
    }
}
