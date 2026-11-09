package com.neo4jlabs.nams.http;

interface JsonCodec {
    String name();

    byte[] encode(Object wireValue);

    <T> T decode(byte[] json, Class<T> wireType);
}
