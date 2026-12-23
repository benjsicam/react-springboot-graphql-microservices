package io.github.benjsicam.blog.search;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param opensearchUrl the OpenSearch cluster, such as http://opensearch:9200 (OPENSEARCH_URL); credentials in it are
 *        sent as a header
 * @param opensearchUsername (OPENSEARCH_USERNAME), when the URL has none
 * @param opensearchPassword (OPENSEARCH_PASSWORD)
 * @param index the name of the read alias, which also prefixes the write alias and the versions of the index
 *        (SEARCH_INDEX)
 * @param pollInterval how often an idle search feed is read (SEARCH_POLL_INTERVAL_MS)
 * @param indexing whether the indexer runs: a test of searches alone may leave it off
 */
@ConfigurationProperties("blog.search")
public record SearchProperties(String opensearchUrl, String opensearchUsername, String opensearchPassword,
        String index, Duration pollInterval, boolean indexing) {

    public SearchProperties {
        opensearchUrl = opensearchUrl == null || opensearchUrl.isBlank() ? "http://localhost:9200" : opensearchUrl;
        index = index == null || index.isBlank() ? "blog-search" : index;
        pollInterval = pollInterval == null ? Duration.ofSeconds(1) : pollInterval;
    }
}
