package com.neo4jlabs.nams.http;

import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.getAllServeEvents;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.stubFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.verify;
import static com.neo4jlabs.nams.testsupport.TestAwaitSupport.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import com.neo4jlabs.nams.workspace.DatabaseMode;
import com.neo4jlabs.nams.workspace.InviteRole;
import com.neo4jlabs.nams.workspace.NewInvitation;
import com.neo4jlabs.nams.workspace.NewWorkspace;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junitpioneer.jupiter.ClearEnvironmentVariable;

/** What the REST transport sends for the workspace operations whose request depends on their input. */
@WireMockTest
@ClearEnvironmentVariable(key = "MEMORY_API_KEY")
@ClearEnvironmentVariable(key = "MEMORY_ENDPOINT")
@ClearEnvironmentVariable(key = "MEMORY_WORKSPACE_ID")
class RestWorkspaceClientTest {
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
                 | {"name":"travel"}
            5    | {"name":"travel","deleteAfterMinutes":5}
            1440 | {"name":"travel","deleteAfterMinutes":1440}
            """)
    void createsAWorkspaceWithTheDeadlineOnlyWhenItIsSet(Integer minutes, String body, WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/workspaces"))
                .willReturn(okJson("{\"id\":\"ws-1\",\"name\":\"travel\",\"status\":\"pending\"}")));

        var created =
                await(RestShortTermMemoryTest.rest(server).workspace().create(new NewWorkspace("travel", minutes)));

        assertThat(created.deleteAt()).isNull();
        verify(postRequestedFor(urlEqualTo("/v1/workspaces")).withRequestBody(equalToJson(body)));
    }

    @ParameterizedTest
    @ValueSource(ints = {-5, 0, 4, 1441})
    void refusesADeadlineThatNamsDoesNotServeBeforeAnyRequest(int minutes, WireMockRuntimeInfo server) {
        var workspace = RestShortTermMemoryTest.rest(server).workspace();
        var temporary = new NewWorkspace("travel", minutes);

        assertThatThrownBy(() -> workspace.create(temporary))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("createWorkspace needs deleteAfterMinutes from 5 to 1440 on the REST transport:"
                        + " NAMS requires it");
        assertThat(getAllServeEvents()).isEmpty();
    }

    @Test
    void refusesASwitchToAnExternalDatabaseWithoutItsConnectionBeforeAnyRequest(WireMockRuntimeInfo server) {
        var workspace = RestShortTermMemoryTest.rest(server).workspace();

        assertThatThrownBy(() -> workspace.switchDatabase(DatabaseMode.EXTERNAL))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("connection");
        assertThat(getAllServeEvents()).isEmpty();
    }

    @Test
    void switchesToAManagedDatabaseWithNoConnection(WireMockRuntimeInfo server) {
        stubFor(put(urlEqualTo("/v1/workspace/database"))
                .willReturn(okJson("{\"mode\":\"managed\",\"status\":\"active\",\"reused\":false}")));

        await(RestShortTermMemoryTest.rest(server).workspace().switchDatabase(DatabaseMode.MANAGED));

        verify(putRequestedFor(urlEqualTo("/v1/workspace/database"))
                .withRequestBody(equalToJson("{\"mode\":\"managed\"}")));
    }

    @Test
    void provisionsWithoutASnapshot(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/workspace/provision")).willReturn(okJson("{\"status\":\"active\"}")));

        await(RestShortTermMemoryTest.rest(server).workspace().provision());

        verify(postRequestedFor(urlEqualTo("/v1/workspace/provision")).withRequestBody(equalToJson("{}")));
    }

    @Test
    void invitesByUserId(WireMockRuntimeInfo server) {
        stubFor(post(urlEqualTo("/v1/workspace/members")).willReturn(okJson("{\"status\":\"updated\"}")));

        var answer = await(RestShortTermMemoryTest.rest(server)
                .workspace()
                .inviteMember(NewInvitation.byUserId("auth0|ivy", InviteRole.VIEWER)));

        verify(postRequestedFor(urlEqualTo("/v1/workspace/members"))
                .withRequestBody(equalToJson("{\"user_id\":\"auth0|ivy\",\"role\":\"viewer\"}")));
        assertThat(answer.status()).isEqualTo("updated");
        assertThat(answer.invitation()).isNull();
    }

    @Test
    void anInvitationNamesExactlyOneOfAnEmailAndAUserId() {
        assertThatThrownBy(() -> new NewInvitation(null, null, InviteRole.VIEWER))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NewInvitation(" ", null, InviteRole.VIEWER))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NewInvitation("ivy@example.com", "auth0|ivy", InviteRole.VIEWER))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> NewInvitation.byEmail("ivy@example.com", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("role");
    }
}
