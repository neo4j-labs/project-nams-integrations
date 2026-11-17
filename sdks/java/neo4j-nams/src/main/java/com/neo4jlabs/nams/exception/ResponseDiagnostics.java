package com.neo4jlabs.nams.exception;

import java.io.Serializable;

record ResponseDiagnostics(String operation, int statusCode, String contentType, String responseBodyExcerpt)
        implements Serializable {}
