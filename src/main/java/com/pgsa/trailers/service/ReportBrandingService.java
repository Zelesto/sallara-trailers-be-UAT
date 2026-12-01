package com.pgsa.trailers.service;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Image;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;

@Service
public class ReportBrandingService {

    private final byte[] logoBytes;
    private final Image logoImage;
    private final String logoDataUri;

    public ReportBrandingService() {
        try (InputStream input = new ClassPathResource("static/logo.png").getInputStream()) {
            this.logoBytes = input.readAllBytes();
            this.logoImage = ImageIO.read(new ByteArrayInputStream(logoBytes));
            if (logoImage == null) {
                throw new IllegalStateException("The configured report logo is not a supported image");
            }
            this.logoDataUri = "data:image/png;base64," + Base64.getEncoder().encodeToString(logoBytes);
        } catch (IOException e) {
            throw new IllegalStateException("Unable to load the report logo from classpath:/static/logo.png", e);
        }
    }

    public byte[] getLogoBytes() {
        return logoBytes.clone();
    }

    public Image getLogoImage() {
        return logoImage;
    }

    public String getLogoDataUri() {
        return logoDataUri;
    }
}
