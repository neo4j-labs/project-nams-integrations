package com.neo4jlabs.nams.exception;

record ResponseDiagnostics(
        String operation,
        int statusCode,
        String contentType,
        String responseBodyExcerpt) {}
