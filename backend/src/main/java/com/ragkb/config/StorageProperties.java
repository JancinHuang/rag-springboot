package com.ragkb.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Local file storage root (app.storage.root); application property, not an env var.
 */
@ConfigurationProperties(prefix = "app.storage")
public class StorageProperties {

    private String root = "./data/uploads";

    public String getRoot() {
        return root;
    }

    public void setRoot(String root) {
        this.root = root;
    }
}
