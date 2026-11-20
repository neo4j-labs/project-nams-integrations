package com.neo4jlabs.nams.ontology;

/**
 * A document to convert into an Ontology draft: its content, or a URL that the service fetches (https only). The
 * constructor throws {@link IllegalArgumentException} when neither is given.
 *
 * @param content the document, or null
 * @param url where the service fetches the document, or null
 * @param format the converter, such as {@code arrows}, or null to let the service detect it
 */
public record ImportDocument(String content, String url, String format) {
    public ImportDocument {
        if ((content == null || content.isEmpty()) && (url == null || url.isEmpty())) {
            throw new IllegalArgumentException("content or url is required");
        }
    }

    /**
     * A document given by its content.
     *
     * @param content the document
     * @param format the converter, or null to let the service detect it
     * @return the document to import
     */
    public static ImportDocument ofContent(String content, String format) {
        return new ImportDocument(content, null, format);
    }

    /**
     * A document that the service fetches.
     *
     * @param url where the service fetches it, https only
     * @param format the converter, or null to let the service detect it
     * @return the document to import
     */
    public static ImportDocument ofUrl(String url, String format) {
        return new ImportDocument(null, url, format);
    }
}
