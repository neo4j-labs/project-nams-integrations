/**
 * Reasoning memory operations.
 *
 * Bridge methods (Silver tier) wrap traces. Volume 5 / hosted-native methods
 * are flatter — steps belong directly to a conversation, with explain &
 * provenance views for the reasoning trail behind any entity.
 */

import { ValidationError } from "../errors.js";
import { requireStringMetadata } from "../metadata.js";
import type { Transport } from "../transport/index.js";
import { userParam } from "../user-id.js";
import type {
  AgentStep,
  AgentStepExplanation,
  CompleteTraceOptions,
  ConversationTrace,
  Entity,
  EntityProvenance,
  GetSimilarTracesOptions,
  ListTracesOptions,
  ReasoningStep,
  ReasoningTrace,
  RecordStepInput,
  RecordToolCallOptions,
  SearchStepsOptions,
  StartTraceOptions,
  StepMatch,
  ToolCall,
  ToolCallStatus,
  ToolStats,
  TracePage,
} from "../types.js";

/** NAMS stores trace metrics as numbers, and JSON has no NaN or Infinity. */
function requireNumberMetrics(
  method: string,
  metrics: Record<string, number> | undefined,
): Record<string, number> | undefined {
  for (const [key, value] of Object.entries(metrics ?? {})) {
    if (!Number.isFinite(value) && value !== undefined) {
      throw new ValidationError(`${method}: metric "${key}" must be a finite number`);
    }
  }
  return metrics;
}

/** NAMS takes tool-call input and output as JSON text: a string as it is, any other value encoded. */
function jsonText(value: unknown): string | undefined {
  return value === undefined || typeof value === "string" ? value : JSON.stringify(value);
}

interface WireToolCall {
  id: string;
  tool_name?: string;
  toolName?: string;
  arguments?: Record<string, unknown>;
  input?: string;
  result?: unknown;
  output?: string;
  status: string;
  duration_ms?: number;
  durationMs?: number;
  error?: string;
  step_id?: string;
  created_at?: string;
}

interface WireStep {
  id: string;
  trace_id?: string;
  session_id?: string;
  step_number?: number;
  thought?: string;
  action?: string;
  observation?: string | null;
  metadata?: Record<string, string>;
  created_at?: string;
  tool_calls?: WireToolCall[];
}

interface WireTrace {
  id: string;
  session_id?: string;
  user_id?: string;
  task?: string;
  steps?: WireStep[];
  outcome?: string | null;
  success?: boolean | null;
  error_kind?: string;
  metrics?: Record<string, number>;
  metadata?: Record<string, string>;
  score?: number;
  started_at?: string;
  completed_at?: string | null;
  updated_at?: string;
}

interface WireStepMatch {
  step: WireStep;
  score?: number;
  task?: string;
  outcome?: string | null;
  success?: boolean | null;
}

interface WireTracePage {
  traces?: WireTrace[];
  has_more?: boolean;
}

interface WireToolStats {
  name: string;
  total_calls: number;
  successful_calls: number;
  failed_calls: number;
  success_rate: number;
  avg_duration_ms?: number | null;
  last_used_at?: string;
}

interface WireAgentStep {
  id: string;
  conversation_id: string;
  trace_id?: string;
  step_number?: number;
  reasoning: string;
  action_taken: string;
  result?: string;
  created_at?: string;
}

interface WireAgentStepExplanation extends WireAgentStep {
  tool_calls?: WireToolCall[];
  influenced_entities?: Array<Record<string, unknown>>;
}

interface WireConversationTrace {
  conversation_id: string;
  steps?: WireAgentStep[];
  tool_calls?: WireToolCall[];
}

interface WireEntityProvenance {
  entity_id: string;
  steps?: WireAgentStep[];
}

function toToolCall(w: WireToolCall): ToolCall {
  return {
    id: w.id,
    toolName: w.tool_name ?? w.toolName ?? "",
    arguments: w.arguments ?? {},
    result: w.result,
    input: w.input,
    output: w.output,
    status: (w.status ?? "success") as ToolCallStatus,
    durationMs: w.duration_ms ?? w.durationMs,
    error: w.error,
    createdAt: w.created_at,
  };
}

function toStep(w: WireStep): ReasoningStep {
  return {
    id: w.id,
    traceId: w.trace_id ?? "",
    sessionId: w.session_id,
    stepNumber: w.step_number ?? 0,
    thought: w.thought,
    action: w.action,
    observation: w.observation ?? undefined,
    metadata: w.metadata,
    createdAt: w.created_at,
    toolCalls: (w.tool_calls ?? []).map(toToolCall),
  };
}

function toTrace(w: WireTrace): ReasoningTrace {
  return {
    id: w.id,
    sessionId: w.session_id ?? "",
    userId: w.user_id,
    task: w.task ?? "",
    steps: (w.steps ?? []).map(toStep),
    outcome: w.outcome ?? undefined,
    success: w.success ?? undefined,
    errorKind: w.error_kind,
    metrics: w.metrics,
    metadata: w.metadata,
    score: w.score,
    startedAt: w.started_at ?? "",
    completedAt: w.completed_at ?? undefined,
    updatedAt: w.updated_at,
  };
}

function toToolStats(w: WireToolStats): ToolStats {
  return {
    name: w.name,
    totalCalls: w.total_calls,
    successfulCalls: w.successful_calls,
    failedCalls: w.failed_calls,
    successRate: w.success_rate,
    avgDurationMs: w.avg_duration_ms ?? undefined,
    lastUsedAt: w.last_used_at,
  };
}

function toAgentStep(w: WireAgentStep): AgentStep {
  return {
    id: w.id,
    conversationId: w.conversation_id,
    traceId: w.trace_id,
    stepNumber: w.step_number,
    reasoning: w.reasoning,
    actionTaken: w.action_taken,
    result: w.result,
    createdAt: w.created_at ?? "",
  };
}

export class ReasoningMemory {
  constructor(private readonly transport: Transport) {}

  // ---- Silver tier (bridge) ----------------------------------------------

  async startTrace(sessionId: string, task: string, options?: StartTraceOptions): Promise<ReasoningTrace> {
    const wire = await this.transport.request<WireTrace>("start_trace", {
      session_id: sessionId,
      task,
      metadata: requireStringMetadata("startTrace", options?.metadata),
      triggered_by_message_id: options?.triggeredByMessageId,
    });
    return toTrace(wire);
  }

  /**
   * Add the next step of a trace. On REST, NAMS requires `thought` and
   * `action`: a step without either, or with either empty, is refused with
   * `ValidationError` before any request.
   */
  async addStep(
    traceId: string,
    options?: { thought?: string; action?: string; observation?: string },
  ): Promise<ReasoningStep> {
    const wire = await this.transport.request<WireStep>("add_step", {
      trace_id: traceId,
      thought: options?.thought,
      action: options?.action,
      observation: options?.observation,
    });
    return toStep(wire);
  }

  async recordToolCall(
    stepId: string,
    toolName: string,
    args: Record<string, unknown>,
    options?: RecordToolCallOptions,
  ): Promise<ToolCall> {
    const wire = await this.transport.request<WireToolCall>("record_tool_call", {
      step_id: stepId,
      tool_name: toolName,
      arguments: args,
      input: jsonText(args),
      result: options?.result,
      output: jsonText(options?.result),
      status: options?.status ?? "success",
      duration_ms: options?.durationMs,
      error: options?.error,
      message_id: options?.messageId,
      touched_entity_ids: options?.touchedEntityIds,
    });
    return toToolCall(wire);
  }

  async completeTrace(
    traceId: string,
    options?: CompleteTraceOptions,
  ): Promise<ReasoningTrace> {
    const wire = await this.transport.request<WireTrace>("complete_trace", {
      trace_id: traceId,
      outcome: options?.outcome,
      success: options?.success,
      error_kind: options?.errorKind,
      metrics: requireNumberMetrics("completeTrace", options?.metrics),
      related_entity_ids: options?.relatedEntityIds,
    });
    return toTrace(wire);
  }

  async getTraceWithSteps(traceId: string): Promise<ReasoningTrace | null> {
    const wire = await this.transport.request<WireTrace | null>("get_trace_with_steps", {
      trace_id: traceId,
    });
    return wire ? toTrace(wire) : null;
  }

  /**
   * One page of traces, newest first, each with its steps and their tool
   * calls. On REST NAMS sends no tool output, which `getTraceWithSteps`
   * reads, and pages by offset: read the next page from `offset` plus the
   * traces read while `hasMore` is true.
   */
  async listTraces(options?: ListTracesOptions): Promise<TracePage> {
    const wire = await this.transport.request<WireTrace[] | WireTracePage>("list_traces", {
      session_id: options?.sessionId,
      limit: options?.limit,
      offset: options?.offset,
      user_id: userParam("listTraces", options?.userId),
    });
    // REST answers with a page; the bridge with the traces alone.
    if (Array.isArray(wire)) return { traces: wire.map(toTrace) };
    return { traces: (wire.traces ?? []).map(toTrace), hasMore: wire.has_more };
  }

  async getToolStats(toolName?: string): Promise<ToolStats[]> {
    const wire = await this.transport.request<WireToolStats[]>("get_tool_stats", {
      tool_name: toolName,
    });
    return wire.map(toToolStats);
  }

  async getSimilarTraces(
    task: string,
    options?: GetSimilarTracesOptions,
  ): Promise<ReasoningTrace[]> {
    const wire = await this.transport.request<WireTrace[]>("get_similar_traces", {
      task,
      limit: options?.limit ?? 5,
      success_only: options?.successOnly ?? true,
      min_score: options?.minScore,
      session_id: options?.sessionId,
      user_id: userParam("getSimilarTraces", options?.userId),
    });
    return wire.map(toTrace);
  }

  /**
   * Steps like the query, each with its trace's task and outcome beside it:
   * past thoughts on similar problems. NAMS ranks the steps by similarity when
   * its embedding service answers, and otherwise matches the text of their
   * thought, action and observation. REST only.
   */
  async searchSteps(query: string, options?: SearchStepsOptions): Promise<StepMatch[]> {
    const wire = await this.transport.request<WireStepMatch[]>("search_steps", {
      query,
      limit: options?.limit,
      success_only: options?.successOnly,
      min_score: options?.minScore,
      user_id: userParam("searchSteps", options?.userId),
    });
    return wire.map((w) => ({
      step: toStep(w.step),
      score: w.score,
      task: w.task,
      outcome: w.outcome ?? undefined,
      success: w.success ?? undefined,
    }));
  }

  /** Records the message that started a trace, for a trace started before it was known. REST only. */
  async linkTraceToMessage(traceId: string, messageId: string): Promise<void> {
    await this.transport.request("link_trace_to_message", { trace_id: traceId, message_id: messageId });
  }

  // ---- Volume 5 / hosted-native methods -----------------------------------

  /** Record one reasoning step under a conversation (hosted REACT model). */
  async recordStep(input: RecordStepInput): Promise<AgentStep> {
    const wire = await this.transport.request<WireAgentStep>("record_step", {
      conversation_id: input.conversationId,
      trace_id: input.traceId,
      reasoning: input.reasoning,
      action_taken: input.actionTaken,
      result: input.result,
      metadata: requireStringMetadata("recordStep", input.metadata),
    });
    return toAgentStep(wire);
  }

  /** List all reasoning steps for one conversation. */
  async listSteps(conversationId: string): Promise<AgentStep[]> {
    const wire = await this.transport.request<WireAgentStep[]>("list_steps", {
      conversation_id: conversationId,
    });
    return wire.map(toAgentStep);
  }

  /** Detailed step explanation with tool calls and influenced entities. */
  async explainStep(stepId: string): Promise<AgentStepExplanation> {
    const wire = await this.transport.request<WireAgentStepExplanation>("explain_step", {
      step_id: stepId,
    });
    return {
      ...toAgentStep(wire),
      toolCalls: (wire.tool_calls ?? []).map(toToolCall),
      influencedEntities: (wire.influenced_entities ?? []).map((e) => ({
        id: String(e["id"] ?? ""),
        name: String(e["name"] ?? ""),
        type: String(e["type"] ?? ""),
        description: e["description"] as string | undefined,
        createdAt: String(e["created_at"] ?? ""),
      })) as Entity[],
    };
  }

  /** Full reasoning trace for a conversation (steps + tool calls). */
  async getTraceByConversation(conversationId: string): Promise<ConversationTrace> {
    const wire = await this.transport.request<WireConversationTrace>(
      "get_trace_by_conversation",
      { conversation_id: conversationId },
    );
    return {
      conversationId: wire.conversation_id,
      steps: (wire.steps ?? []).map(toAgentStep),
      toolCalls: (wire.tool_calls ?? []).map(toToolCall),
    };
  }

  /** All reasoning steps that influenced an entity's creation.
   *
   * Hosted REST returns the chain under `provenance`; bridge / older
   * responses use `steps`. Accept either.
   */
  async getEntityProvenance(entityId: string): Promise<EntityProvenance> {
    const wire = await this.transport.request<
      WireEntityProvenance & { provenance?: WireAgentStep[] }
    >("get_entity_provenance", { entity_id: entityId });
    const rawSteps = wire.steps ?? wire.provenance ?? [];
    return {
      entityId: wire.entity_id,
      steps: rawSteps.map(toAgentStep),
    };
  }
}
