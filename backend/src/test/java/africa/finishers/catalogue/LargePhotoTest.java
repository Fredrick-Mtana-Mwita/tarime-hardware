package africa.finishers.catalogue;

import africa.finishers.catalogue.application.ProductPhotos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;

class LargePhotoTest {
    /** Free hosting gives the server about 300 MB of heap, and running out of memory would restart the whole shop. */
    @Test void theLargestAcceptedPhotoFitsInASmallServersMemory(@TempDir Path folder) throws Exception {
        for(String format:new String[]{"jpeg","png"}){
            var picture=new BufferedImage(8000,6200,BufferedImage.TYPE_INT_RGB);
            var paint=picture.createGraphics();paint.setColor(Color.RED);paint.fillRect(0,0,4000,6200);paint.setColor(Color.BLUE);paint.fillRect(4000,0,4000,6200);paint.dispose();
            Path upload=folder.resolve("upload."+format),result=folder.resolve("result-"+format+".jpg"),log=folder.resolve(format+".log");
            ImageIO.write(picture,format,upload.toFile());
            // A separate process, because the limit has to apply to the whole program.
            var process=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java").toString(),"-Xmx160m","-Djava.awt.headless=true",
                    "-cp",Path.of("target","classes")+java.io.File.pathSeparator+Path.of("target","test-classes"),LargePhotoTest.class.getName()+"$Upload",upload.toString(),result.toString())
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start();
            assertThat(process.waitFor(60,TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).as(Files.readString(log)).isZero();
            var published=ImageIO.read(new ByteArrayInputStream(Files.readAllBytes(result)));
            assertThat(published.getWidth()).isEqualTo(1600);assertThat(published.getHeight()).isEqualTo(1240);
            assertThat(new Color(published.getRGB(200,600)).getRed()).isGreaterThan(200);
            assertThat(new Color(published.getRGB(1400,600)).getBlue()).isGreaterThan(200);
        }
    }
    public static final class Upload {
        public static void main(String[] files) throws Exception {
            Files.write(Path.of(files[1]),ProductPhotos.process(Files.readAllBytes(Path.of(files[0]))).jpeg());
        }
    }
}
