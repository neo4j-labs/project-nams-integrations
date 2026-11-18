package com.neo4jlabs.nams.reasoning;

import java.util.List;

/**
 * One page of Reasoning Traces, in service order, newest first.
 *
 * @param traces an immutable list of Reasoning Traces, each with its Reasoning Steps and their Tool Calls
 * @param hasMore whether the hosted service has Reasoning Traces past this page; the bridge transport reports false
 */
public record TracePage(List<ReasoningTrace> traces, boolean hasMore) {
    public TracePage {
        traces = traces == null ? List.of() : List.copyOf(traces);
    }
}
