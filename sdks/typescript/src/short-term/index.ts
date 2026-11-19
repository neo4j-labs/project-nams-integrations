/**
 * Short-term (conversational) memory operations.
 *
 * Bridge methods (Bronze tier) speak the TCK BaseAdapter contract.
 * Hosted methods speak the Volume 5 / Platinum tier hosted service operations.
 */

import { ValidationError } from "../errors.js";
import type { Transport } from "../transport/index.js";
import { userParam } from "../user-id.js";
import type {
  AddMessageOptions,
  BulkMessageInput,
  ClearSessionOptions,
  Conversation,
  ConversationContext,
  ConversationPage,
  CreateConversationOptions,
  DeleteConversationOptions,
  DeleteConversationResult,
  ExtractionState,
  ExtractionStatus,
  GetConversationOptions,
  ListConversationsOptions,
  ListSessionsOptions,
  Message,
  MessageRole,
  Observation,
  PurgeCounts,
  Reflection,
  SearchMessagesOptions,
  SessionInfo,
} from "../types.js";

/**
 * Resolve the conversation/session id for a NAMS-scoped short-term call.
 * `sessionId` is canonical; `conversationId` is an alias. `sessionId` wins when
 * both are supplied; a clear error names both when neither is.
 */
function resolveConversationId(
  sessionId: string | undefined,
  conversationId: string | undefined,
  method: string,
): string {
  const resolved = sessionId ?? conversationId;
  if (resolved === undefined) {
    throw new ValidationError(
      `${method} requires sessionId (alias: conversationId) — the NAMS API is ` +
        `conversation-scoped.`,
    );
  }
  return resolved;
}

function requireStringMetadata(
  method: string,
  metadata: Record<string, string> | undefined,
): Record<string, string> | undefined {
  for (const [key, value] of Object.entries(metadata ?? {})) {
    if (typeof value !== "string" && value !== undefined) {
      throw new ValidationError(`${method}: metadata "${key}" must be a string`);
    }
  }
  return metadata;
}

/** NAMS sends strings only, but the TCK reference bridge adds a search's similarity as a number. */
function readMetadata(metadata: Record<string, unknown>): Record<string, string> {
  return Object.fromEntries(
    Object.entries(metadata).map(([key, value]) => [
      key,
      typeof value === "string" ? value : JSON.stringify(value),
    ]),
  );
}

/** Wire format from the bridge protocol (snake_case). */
interface WireMessage {
  id: string;
  role: string;
  content: string;
  timestamp?: string;
  created_at?: string;
  embedding?: number[];
  metadata?: Record<string, unknown>;
  conversation_id?: string;
  score?: number;
}

interface WireConversation {
  id: string;
  session_id?: string;
  messages?: WireMessage[];
  message_count?: number;
  title?: string;
  created_at?: string;
  updated_at?: string;
  workspace_id?: string;
  user_id?: string;
  metadata?: Record<string, unknown>;
  truncated?: boolean;
}

/** REST answers with a page; the bridge with the conversations alone. */
type WireConversationPage =
  | WireConversation[]
  | { conversations?: WireConversation[]; next_cursor?: string };

interface WireSessionInfo {
  session_id?: string;
  id?: string;
  message_count: number;
  created_at: string;
  updated_at?: string;
  user_id?: string;
}

interface WireObservation {
  id: string;
  conversation_id: string;
  content: string;
  window_start?: string;
  window_end?: string;
  source_msg_ids?: string[];
  created_at: string;
}

interface WireReflection {
  id: string;
  conversation_id: string;
  content: string;
  source_obs_ids?: string[];
  superseded_by_id?: string;
  created_at: string;
}

interface WireExtractionStatus {
  messages?: {
    id: string;
    role: string;
    status: string;
    last_run_at?: string | null;
    attempts?: number;
    error?: string | null;
  }[];
  summary?: Partial<Record<ExtractionState, number>>;
}

interface WireContext {
  reflections?: WireReflection[];
  observations?: WireObservation[];
  recent_messages?: WireMessage[];
}

function toMessage(w: WireMessage): Message {
  return {
    id: w.id,
    role: (w.role ?? "user") as MessageRole,
    content: w.content,
    timestamp: w.timestamp ?? w.created_at ?? "",
    embedding: w.embedding,
    metadata: readMetadata(w.metadata ?? {}),
    conversationId: w.conversation_id,
    ...(typeof w.score === "number" ? { score: w.score } : {}),
  };
}

function toConversation(w: WireConversation): Conversation {
  return {
    id: w.id,
    sessionId: w.session_id ?? w.id,
    messages: (w.messages ?? []).map(toMessage),
    messageCount: w.message_count,
    title: w.title,
    createdAt: w.created_at ?? "",
    updatedAt: w.updated_at,
    workspaceId: w.workspace_id,
    userId: w.user_id,
    ...(w.metadata != null ? { metadata: readMetadata(w.metadata) } : {}),
    truncated: w.truncated,
  };
}

function toSessionInfo(w: WireSessionInfo): SessionInfo {
  return {
    sessionId: w.session_id ?? w.id ?? "",
    messageCount: w.message_count ?? 0,
    createdAt: w.created_at,
    updatedAt: w.updated_at,
  };
}

function toObservation(w: WireObservation): Observation {
  return {
    id: w.id,
    conversationId: w.conversation_id,
    content: w.content,
    windowStart: w.window_start,
    windowEnd: w.window_end,
    sourceMsgIds: w.source_msg_ids,
    createdAt: w.created_at,
  };
}

function toReflection(w: WireReflection): Reflection {
  return {
    id: w.id,
    conversationId: w.conversation_id,
    content: w.content,
    sourceObsIds: w.source_obs_ids,
    supersededById: w.superseded_by_id,
    createdAt: w.created_at,
  };
}

export class ShortTermMemory {
  constructor(private readonly transport: Transport) {}

  // ---- Bronze tier (bridge) ----------------------------------------------

  async addMessage(
    sessionId: string | undefined,
    role: MessageRole,
    content: string,
    options?: AddMessageOptions,
  ): Promise<Message> {
    const conv = resolveConversationId(sessionId, options?.conversationId, "addMessage");
    const wire = await this.transport.request<WireMessage>("add_message", {
      session_id: conv,
      role,
      content,
      metadata: requireStringMetadata("addMessage", options?.metadata),
    });
    return toMessage(wire);
  }

  /**
   * The conversation's messages, oldest first. NAMS returns only the newest
   * `limit` messages (50 by default, 200 at most); over REST, `truncated`
   * tells that older ones may exist.
   */
  async getConversation(
    sessionId: string | undefined,
    options?: GetConversationOptions,
  ): Promise<Conversation> {
    const conv = resolveConversationId(sessionId, options?.conversationId, "getConversation");
    const wire = await this.transport.request<WireConversation>("get_conversation", {
      session_id: conv,
      limit: options?.limit,
    });
    return toConversation(wire);
  }

  async searchMessages(query: string, options?: SearchMessagesOptions): Promise<Message[]> {
    // `sessionId` is canonical, `conversationId` an alias (sessionId wins).
    const conv = options?.sessionId ?? options?.conversationId;
    const threshold = options?.threshold;
    const wire = await this.transport.request<WireMessage[]>("search_messages", {
      query,
      session_id: conv,
      limit: options?.limit ?? 10,
      threshold,
      user_id: userParam("searchMessages", options?.userId),
    });
    const messages = wire.map(toMessage);
    // Hosted NAMS takes no threshold, so the score is checked here.
    if (threshold === undefined) return messages;
    return messages.filter((m) => m.score === undefined || m.score >= threshold);
  }

  async listSessions(options?: ListSessionsOptions): Promise<SessionInfo[]> {
    const wire = await this.transport.request<WireSessionInfo[]>("list_sessions", {
      limit: options?.limit ?? 100,
    });
    return wire.map(toSessionInfo);
  }

  async deleteMessage(messageId: string): Promise<boolean> {
    const result = await this.transport.request<{ deleted: boolean }>("delete_message", {
      message_id: messageId,
    });
    return result.deleted;
  }

  async clearSession(
    sessionId: string | undefined,
    options?: ClearSessionOptions,
  ): Promise<void> {
    const conv = resolveConversationId(sessionId, options?.conversationId, "clearSession");
    await this.transport.request("clear_session", { session_id: conv });
  }

  // ---- Volume 5 / hosted-native methods -----------------------------------

  /** Create a new conversation (hosted service). */
  async createConversation(options: CreateConversationOptions): Promise<Conversation> {
    const wire = await this.transport.request<WireConversation>("create_conversation", {
      user_id: options.userId,
      metadata: requireStringMetadata("createConversation", options.metadata),
    });
    return toConversation(wire);
  }

  /**
   * List one page of the conversations the API key has access to, newest
   * first. NAMS's page holds 50 by default and 200 at most; pass the page's
   * `nextCursor` as `cursor` to read the next one.
   */
  async listConversations(options?: ListConversationsOptions): Promise<ConversationPage> {
    const wire = await this.transport.request<WireConversationPage>("list_conversations", {
      limit: options?.limit,
      user_id: userParam("listConversations", options?.userId),
      cursor: options?.cursor,
    });
    if (Array.isArray(wire)) return { conversations: wire.map(toConversation) };
    return {
      conversations: (wire.conversations ?? []).map(toConversation),
      nextCursor: wire.next_cursor || undefined,
    };
  }

  /** Fetch conversation metadata (no messages). */
  async getConversationMetadata(conversationId: string): Promise<Conversation> {
    const wire = await this.transport.request<WireConversation>("get_conversation_metadata", {
      conversation_id: conversationId,
    });
    return toConversation(wire);
  }

  /**
   * Delete a conversation and all its messages. The entities extracted from
   * it stay unless `purge` asks for their removal.
   */
  async deleteConversation(
    conversationId: string,
    options?: DeleteConversationOptions,
  ): Promise<DeleteConversationResult> {
    const wire = await this.transport.request<{ purged?: PurgeCounts } | undefined>(
      "delete_conversation",
      { conversation_id: conversationId, purge: options?.purge },
    );
    return wire?.purged ? { purged: wire.purged } : {};
  }

  /**
   * Where entity extraction stands for each of the conversation's messages,
   * oldest first. A conversation that does not exist has no messages. REST
   * only: the bridge transport fails with `NotSupportedError`.
   */
  async getExtractionStatus(conversationId: string): Promise<ExtractionStatus> {
    const wire = await this.transport.request<WireExtractionStatus>("get_extraction_status", {
      conversation_id: conversationId,
    });
    return {
      messages: (wire.messages ?? []).map((m) => ({
        id: m.id,
        role: m.role as MessageRole,
        status: m.status as ExtractionState,
        ...(m.last_run_at != null ? { lastRunAt: m.last_run_at } : {}),
        attempts: m.attempts ?? 0,
        ...(m.error != null ? { error: m.error } : {}),
      })),
      summary: wire.summary ?? {},
    };
  }

  /**
   * Three-tier conversational context (reflections + observations + recent
   * messages). The richest input you can hand an LLM about a conversation.
   */
  async getContext(conversationId: string): Promise<ConversationContext> {
    const wire = await this.transport.request<WireContext>("get_context", {
      conversation_id: conversationId,
    });
    return {
      reflections: (wire.reflections ?? []).map(toReflection),
      observations: (wire.observations ?? []).map(toObservation),
      recentMessages: (wire.recent_messages ?? []).map(toMessage),
    };
  }

  /** Bulk-add up to 100 messages in one request. */
  async bulkAddMessages(
    conversationId: string,
    messages: BulkMessageInput[],
  ): Promise<Message[]> {
    if (messages.length > 100) {
      throw new Error("bulkAddMessages accepts a maximum of 100 messages per call.");
    }
    for (const message of messages) requireStringMetadata("bulkAddMessages", message.metadata);
    const wire = await this.transport.request<WireMessage[]>("bulk_add_messages", {
      conversation_id: conversationId,
      messages,
    });
    return wire.map(toMessage);
  }

  /** Auto-generated message-window summaries. */
  async getObservations(
    conversationId: string,
    options?: { limit?: number },
  ): Promise<Observation[]> {
    const wire = await this.transport.request<WireObservation[]>("get_observations", {
      conversation_id: conversationId,
      limit: options?.limit,
    });
    return wire.map(toObservation);
  }

  /** Higher-level reflections derived from observations. */
  async getReflections(conversationId: string): Promise<Reflection[]> {
    const wire = await this.transport.request<WireReflection[]>("get_reflections", {
      conversation_id: conversationId,
    });
    return wire.map(toReflection);
  }
}
