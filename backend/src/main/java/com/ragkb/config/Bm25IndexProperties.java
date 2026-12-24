package com.ragkb.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Local Lucene BM25 index configuration. Path is an application property (app.bm25.index-path),
 * not an environment variable.
 */
@ConfigurationProperties(prefix = "app.bm25")
public class Bm25IndexProperties {

    private String indexPath = "./data/bm25-index";

    public String getIndexPath() {
        return indexPath;
    }

    public void setIndexPath(String indexPath) {
        this.indexPath = indexPath;
    }
}
