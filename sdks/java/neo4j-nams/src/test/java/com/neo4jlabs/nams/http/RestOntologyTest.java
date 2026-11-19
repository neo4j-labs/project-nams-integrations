package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.neo4jlabs.nams.http.RestShortTermMemoryTest.rest;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import org.junit.jupiter.api.Test;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

/** The active ontology read over REST. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
class RestOntologyTest {
    @Test
    void getActiveHasNoDocumentWhenTheServiceSendsNoOntology(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/ontologies/active")).willReturn(okJson("""
                {"version":{"id":"ov_1","ontology_id":"ont_1","revision":1,"validation_mode":"strict"}}
                """)));

        var active = await(rest(server).ontology().getActive());

        assertThat(active.document()).isNull();
        assertThat(active.versionId()).isEqualTo("ov_1");
    }

    @Test
    void getActiveIsEmptyWhenTheServiceSendsNeither(WireMockRuntimeInfo server) {
        stubFor(get(urlEqualTo("/v1/ontologies/active")).willReturn(okJson("{}")));

        var active = await(rest(server).ontology().getActive());

        assertThat(active.document()).isNull();
        assertThat(active.versionId()).isNull();
    }
}
