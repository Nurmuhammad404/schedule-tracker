package app.tools;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.SnapshotParameters;
import javafx.scene.effect.DropShadow;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polyline;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javax.imageio.ImageIO;

/**
 * Draws the app icon at 1024×1024 on the macOS icon grid (an 824 px body with room for the shadow)
 * and writes a PNG; scripts/release/make-icon.sh turns it into an .icns. Kept in code so the icon can
 * be regenerated and tweaked without design tools.
 */
public final class IconGenerator {

    private static final double SIZE = 1024;
    private static final double BODY = 824;
    private static final double MARGIN = (SIZE - BODY) / 2;

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "target/icon-1024.png");
        Files.createDirectories(output.toAbsolutePath().getParent());
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                write(snapshot(icon()), output);
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
        System.out.println("wrote " + output.toAbsolutePath());
    }

    static Group icon() {
        Rectangle canvas = new Rectangle(SIZE, SIZE, Color.TRANSPARENT);

        Rectangle body = new Rectangle(MARGIN, MARGIN, BODY, BODY);
        body.setArcWidth(370);
        body.setArcHeight(370);
        body.setFill(new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#5B9BFF")), new Stop(1, Color.web("#2457D6"))));
        body.setEffect(new DropShadow(28, 0, 12, Color.rgb(0, 0, 0, 0.30)));

        // A white planner card with a darker binding strip and two rings.
        Rectangle card = new Rectangle(262, 282, 500, 470);
        card.setArcWidth(96);
        card.setArcHeight(96);
        card.setFill(Color.WHITE);
        card.setEffect(new DropShadow(18, 0, 6, Color.rgb(10, 30, 90, 0.35)));
        Rectangle strip = new Rectangle(262, 282, 500, 120);
        strip.setArcWidth(96);
        strip.setArcHeight(96);
        strip.setFill(Color.web("#1C3E9E"));
        Rectangle stripBase = new Rectangle(262, 350, 500, 52);
        stripBase.setFill(Color.web("#1C3E9E"));
        Rectangle ringLeft = ring(372);
        Rectangle ringRight = ring(612);

        Polyline check = new Polyline(370, 575, 465, 665, 650, 470);
        check.setStroke(Color.web("#2BB24C"));
        check.setStrokeWidth(64);
        check.setStrokeLineCap(StrokeLineCap.ROUND);
        check.setStrokeLineJoin(StrokeLineJoin.ROUND);
        check.setFill(null);

        // A timer badge overlapping the card's corner.
        Circle badge = new Circle(735, 730, 118, Color.web("#FF9F0A"));
        badge.setStroke(Color.WHITE);
        badge.setStrokeWidth(22);
        Line minute = hand(735, 730, 735, 655);
        Line hour = hand(735, 730, 790, 730);

        return new Group(canvas, body, card, strip, stripBase, ringLeft, ringRight, check, badge, minute, hour);
    }

    private static Rectangle ring(double x) {
        Rectangle ring = new Rectangle(x, 245, 40, 92);
        ring.setArcWidth(40);
        ring.setArcHeight(40);
        ring.setFill(Color.web("#EEF3FF"));
        return ring;
    }

    private static Line hand(double x1, double y1, double x2, double y2) {
        Line line = new Line(x1, y1, x2, y2);
        line.setStroke(Color.WHITE);
        line.setStrokeWidth(26);
        line.setStrokeLineCap(StrokeLineCap.ROUND);
        return line;
    }

    private static WritableImage snapshot(Group icon) {
        SnapshotParameters parameters = new SnapshotParameters();
        parameters.setFill(Color.TRANSPARENT);
        parameters.setViewport(new javafx.geometry.Rectangle2D(0, 0, SIZE, SIZE));
        return icon.snapshot(parameters, null);
    }

    private static void write(WritableImage image, Path output) {
        PixelReader pixels = image.getPixelReader();
        int size = (int) image.getWidth();
        BufferedImage buffered = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                buffered.setRGB(x, y, pixels.getArgb(x, y));
            }
        }
        try {
            ImageIO.write(buffered, "png", output.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private IconGenerator() {
    }
}
