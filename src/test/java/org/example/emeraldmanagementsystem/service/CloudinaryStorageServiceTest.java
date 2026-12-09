package org.example.emeraldmanagementsystem.service;

import com.cloudinary.Cloudinary;
import com.cloudinary.Uploader;
import org.example.emeraldmanagementsystem.config.CloudinaryProperties;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CloudinaryStorageServiceTest {
    @Test
    void deletesOnlyCloudinaryImagesForConfiguredCloud() throws Exception {
        Cloudinary cloudinary = mock(Cloudinary.class);
        Uploader uploader = mock(Uploader.class);
        when(cloudinary.uploader()).thenReturn(uploader);
        when(uploader.destroy(eq("incidents/2026/12/image-id"), anyMap()))
                .thenReturn(Map.of("result", "ok"));

        CloudinaryProperties properties = new CloudinaryProperties();
        properties.setCloudName("emerald-cloud");
        CloudinaryStorageService service = new CloudinaryStorageService(cloudinary, properties);

        service.delete(
                "https://res.cloudinary.com/emerald-cloud/image/upload/v1763946600/incidents/2026/12/image-id.jpg"
        );
        service.delete("https://res.cloudinary.com/another-cloud/image/upload/incidents/image-id.jpg");
        service.delete("https://example.com/image.jpg");

        verify(uploader).destroy(eq("incidents/2026/12/image-id"), anyMap());
        verify(uploader, never()).destroy(eq("incidents/image-id"), anyMap());
    }
}
