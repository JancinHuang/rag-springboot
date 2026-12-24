package com.ragkb.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * RRF fusion tuning (app.rrf.k); application property, not an env var. Default k = 60.
 */
@ConfigurationProperties(prefix = "app.rrf")
public class RrfProperties {

    private int k = 60;

    public int getK() {
        return k;
    }

    public void setK(int k) {
        this.k = k;
    }
}
