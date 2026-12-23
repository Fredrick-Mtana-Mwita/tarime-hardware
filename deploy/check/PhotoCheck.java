import africa.finishers.catalogue.application.ProductPhotos;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

/** Run by .github/workflows/deploy-check.yml: the largest accepted photo must be processed inside the production image. */
public class PhotoCheck {
    public static void main(String[] args) throws Exception {
        var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(8000,6200,BufferedImage.TYPE_INT_RGB),"jpeg",out);
        var photo=ProductPhotos.process(out.toByteArray());
        if(photo.width()!=1600||photo.height()!=1240)throw new IllegalStateException("Unexpected photo size");
        System.out.println("50-megapixel photo processed: "+photo.width()+"x"+photo.height());
    }
}
