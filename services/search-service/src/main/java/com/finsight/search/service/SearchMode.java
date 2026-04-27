package com.finsight.search.service;

public enum SearchMode {
    /** Pure BM25 keyword ranking on the content field. */
    KEYWORD,
    /** Pure cosine similarity kNN on the embedding field. */
    SEMANTIC,
    /** Keyword + semantic combined with Reciprocal Rank Fusion. */
    HYBRID
}
