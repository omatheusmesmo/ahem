package dev.omatheusmesmo.ahem.adapter.out.media;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Objects;
import java.util.ServiceConfigurationError;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import dev.omatheusmesmo.ahem.application.media.ImageTranscodingUnavailableException;
import dev.omatheusmesmo.ahem.application.media.InstagramImagePolicy;
import dev.omatheusmesmo.ahem.application.media.MediaConfig;
import dev.omatheusmesmo.ahem.application.port.ImageTranscoder;
import dev.omatheusmesmo.ahem.domain.DomainException;

@ApplicationScoped
public class AwtImageTranscoder implements ImageTranscoder {

    private final Color background;
    private final float quality;

    @Inject
    public AwtImageTranscoder(MediaConfig config) {
        this(parseBackground(config.instagramJpegBackground()), config.instagramJpegQuality());
    }

    AwtImageTranscoder(Color background, double quality) {
        if (!Double.isFinite(quality) || quality < 0 || quality > 1) {
            throw new IllegalStateException("ahem.media.instagram-jpeg-quality must be between 0 and 1");
        }
        this.background = Objects.requireNonNull(background, "background");
        this.quality = (float) quality;
    }

    @Override
    public TranscodedImage transcodePngToJpeg(Path png, Path jpeg) throws IOException {
        return guarded(png, jpeg, InstagramImagePolicy.MAX_WIDTH);
    }

    @Override
    public TranscodedImage transcodePngToJpegAtFullSize(Path png, Path jpeg) throws IOException {
        return guarded(png, jpeg, Integer.MAX_VALUE);
    }

    private TranscodedImage guarded(Path png, Path jpeg, int subsampleWidth) throws IOException {
        try {
            return transcode(png, jpeg, subsampleWidth);
        } catch (LinkageError | ServiceConfigurationError failure) {
            throw new ImageTranscodingUnavailableException(failure);
        }
    }

    private TranscodedImage transcode(Path png, Path jpeg, int subsampleWidth) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(png.toFile())) {
            if (input == null) {
                throw new IOException("PNG input could not be opened");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                throw new ImageTranscodingUnavailableException();
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                BufferedImage decoded = subsampleWidth == Integer.MAX_VALUE
                        ? decodeOrRefuse(reader)
                        : decode(reader, subsampleWidth);
                try {
                    BufferedImage flattened = flatten(decoded);
                    try {
                        return writeJpeg(flattened, jpeg);
                    } finally {
                        flattened.flush();
                    }
                } finally {
                    decoded.flush();
                }
            } finally {
                reader.dispose();
            }
        }
    }

    private static BufferedImage decodeOrRefuse(ImageReader reader) {
        try {
            return decode(reader, Integer.MAX_VALUE);
        } catch (IOException | RuntimeException failure) {
            throw new DomainException("The PNG image could not be decoded, export it again");
        }
    }

    private static BufferedImage decode(ImageReader reader, int subsampleWidth) throws IOException {
        int sourceWidth = reader.getWidth(0);
        int sourceHeight = reader.getHeight(0);
        if (sourceWidth <= 0 || sourceHeight <= 0) {
            throw new IOException("PNG dimensions are invalid");
        }
        int sample = Math.max(1, sourceWidth / subsampleWidth);
        var parameters = reader.getDefaultReadParam();
        if (sample > 1) {
            parameters.setSourceSubsampling(sample, sample, 0, 0);
        }
        BufferedImage decoded = reader.read(0, parameters);
        if (decoded == null) {
            throw new IOException("PNG image could not be decoded");
        }
        return decoded;
    }

    private BufferedImage flatten(BufferedImage source) {
        int width = source.getWidth();
        int height = source.getHeight();
        BufferedImage flattened = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        int[] row = new int[width];
        int backgroundRed = background.getRed();
        int backgroundGreen = background.getGreen();
        int backgroundBlue = background.getBlue();
        for (int y = 0; y < height; y++) {
            source.getRGB(0, y, width, 1, row, 0, width);
            for (int x = 0; x < width; x++) {
                int argb = row[x];
                int alpha = argb >>> 24;
                int inverseAlpha = 255 - alpha;
                int red = (((argb >>> 16) & 0xFF) * alpha + backgroundRed * inverseAlpha + 127) / 255;
                int green = (((argb >>> 8) & 0xFF) * alpha + backgroundGreen * inverseAlpha + 127) / 255;
                int blue = ((argb & 0xFF) * alpha + backgroundBlue * inverseAlpha + 127) / 255;
                row[x] = (red << 16) | (green << 8) | blue;
            }
            flattened.setRGB(0, y, width, 1, row, 0, width);
        }
        return flattened;
    }

    private TranscodedImage writeJpeg(BufferedImage image, Path jpeg) throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            throw new ImageTranscodingUnavailableException();
        }
        ImageWriter writer = writers.next();
        try {
            try (ImageOutputStream output = ImageIO.createImageOutputStream(jpeg.toFile())) {
                if (output == null) {
                    throw new IOException("JPEG output could not be opened");
                }
                writer.setOutput(output);
                ImageWriteParam parameters = writer.getDefaultWriteParam();
                parameters.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                parameters.setCompressionQuality(quality);
                if (parameters.canWriteProgressive()) {
                    parameters.setProgressiveMode(ImageWriteParam.MODE_DISABLED);
                }
                writer.write(null, new IIOImage(image, null, null), parameters);
                output.flush();
            }
            return new TranscodedImage(image.getWidth(), image.getHeight(), Files.size(jpeg));
        } finally {
            writer.dispose();
        }
    }

    private static Color parseBackground(String value) {
        if (value == null || !value.matches("#[0-9A-Fa-f]{6}")) {
            throw new IllegalStateException("ahem.media.instagram-jpeg-background must be a #RRGGBB colour");
        }
        return new Color(Integer.parseInt(value.substring(1), 16));
    }
}
