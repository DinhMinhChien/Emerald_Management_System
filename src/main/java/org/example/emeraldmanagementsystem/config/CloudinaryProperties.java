package org.example.emeraldmanagementsystem.config;

import lombok.Getter;
import lombok.Setter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "cloudinary")
public class CloudinaryProperties {
    @NotBlank
    @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "must be a resolved Cloudinary cloud name")
    private String cloudName;

    @NotBlank
    @Pattern(regexp = "^(?!.*\\$\\{).+$", message = "must be a resolved Cloudinary API key")
    private String apiKey;

    @NotBlank
    @Pattern(regexp = "^(?!.*\\$\\{).+$", message = "must be a resolved Cloudinary API secret")
    private String apiSecret;
}