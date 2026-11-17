package com.neo4jlabs.nams.http.internal;

import com.neo4jlabs.nams.http.HttpTransport;
import java.util.concurrent.Executor;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

/** Creates the built-in {@link HttpTransport} adapters over an application-owned HTTP client. */
public final class HttpTransports {

    /**
     * Creates a transport that sends blocking exchanges through a Spring {@code RestClient} on the
     * given executor. Performs no I/O.
     *
     * @param restClient the application's client
     * @param executor runs each blocking exchange
     * @return the transport
     * @throws NullPointerException if an argument is null
     */
    public static HttpTransport select(RestClient restClient, Executor executor) {
        return new RestClientHttpTransport(restClient, executor);
    }

    /**
     * Creates a transport that sends exchanges through a Spring {@code WebClient}. Performs no I/O.
     *
     * @param webClient the application's client
     * @return the transport
     * @throws NullPointerException if the client is null
     */
    public static HttpTransport select(WebClient webClient) {
        return new WebClientHttpTransport(webClient);
    }

    /**
     * Creates a transport that sends exchanges through a JDK {@code HttpClient}. Performs no I/O.
     *
     * @param httpClient the application's client
     * @return the transport
     * @throws NullPointerException if the client is null
     */
    public static HttpTransport select(java.net.http.HttpClient httpClient) {
        return new JdkHttpTransport(httpClient);
    }
}
