package org.example.emeraldmanagementsystem.config;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;

class CloudinaryPropertiesTest {
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void rejectsUnresolvedCloudinaryEnvironmentPlaceholders() {
        CloudinaryProperties properties = new CloudinaryProperties();
        properties.setCloudName("${CLOUDINARY_CLOUD_NAME}");
        properties.setApiKey("${CLOUDINARY_API_KEY}");
        properties.setApiSecret("${CLOUDINARY_API_SECRET}");

        assertFalse(validator.validate(properties).isEmpty());
    }
}
