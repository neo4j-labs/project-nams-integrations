/**
 * @neo4j-labs/nams — TypeScript client for the Neo4j Agent Memory Service.
 *
 * Usage against the hosted service:
 *
 *     import { MemoryClient } from "@neo4j-labs/nams";
 *
 *     // Reads MEMORY_API_KEY and MEMORY_ENDPOINT from env; defaults to the hosted endpoint.
 *     const client = new MemoryClient();
 *
 *     const conv = await client.shortTerm.createConversation({ userId: "alice" });
 *     await client.shortTerm.addMessage(conv.id, "user", "Hello!");
 *     const ctx = await client.shortTerm.getContext(conv.id);
 *
 * Bridge transport for TCK conformance testing is available via the
 * `@neo4j-labs/nams/testing` subpath.
 */

export { MemoryClient } from "./client.js";

// Types — short-term
export type {
  Message,
  Conversation,
  SessionInfo,
  ConversationPage,
  ConversationContext,
  DeleteConversationResult,
  PurgeCounts,
  ExtractionState,
  ExtractionStatus,
  MessageExtractionStatus,
  Observation,
  Reflection,
  MessageRole,
} from "./types.js";

// Types — long-term
export type {
  Entity,
  EntityType,
  HostedEntityType,
  EntityRelationshipRef,
  EntityResolution,
  EntityHistory,
  EntityMention,
  EntityGraph,
  EntityPage,
  EntitySort,
  SortOrder,
  RelatedEntity,
  RelatedEntityList,
  ExpandedGraph,
  ExpandedNode,
  ExpandedEdge,
  NewEntity,
  BulkEntitiesResult,
  BulkEntityOutcome,
  NewRelationship,
  BulkRelationshipsResult,
  BulkRelationshipOutcome,
  EntityGraphNode,
  EntityGraphEdge,
  EntityFeedbackResult,
  EntityMergeResult,
  Preference,
  Fact,
  Relationship,
  UserMemoryDeletion,
  UserMemoryCounts,
} from "./types.js";

// Types — reasoning
export type {
  ReasoningTrace,
  TracePage,
  ReasoningStep,
  StepMatch,
  ToolCall,
  ToolCallStatus,
  ToolStats,
  AgentStep,
  AgentStepExplanation,
  ConversationTrace,
  EntityProvenance,
} from "./types.js";

// Types — query / auth
export type { CypherResult, ApiKey, ApiKeyCategory, AccessTokenPair } from "./types.js";

// Options
export type {
  MemoryClientOptions,
  TransportMode,
  AddMessageOptions,
  GetConversationOptions,
  SearchMessagesOptions,
  ListSessionsOptions,
  SearchEntitiesOptions,
  SearchPreferencesOptions,
  GetRelatedEntitiesOptions,
  GetEntityByNameOptions,
  ListTracesOptions,
  StartTraceOptions,
  RecordToolCallOptions,
  CompleteTraceOptions,
  AddRelationshipOptions,
  GetSimilarTracesOptions,
  SearchStepsOptions,
  CreateConversationOptions,
  ListConversationsOptions,
  DeleteConversationOptions,
  ConversationPurge,
  BulkMessageInput,
  ListEntitiesOptions,
  GetEntityOptions,
  GetEntityHistoryOptions,
  GetEntityGraphOptions,
  CountEntitiesOptions,
  ExpandGraphOptions,
  UpdateEntityOptions,
  SetEntityFeedbackOptions,
  RecordStepInput,
  CreateApiKeyInput,
} from "./types.js";

// Transports
export type { Transport } from "./transport/index.js";
export { RestTransport } from "./transport/index.js";
export type { RestTransportOptions, TokenProvider } from "./transport/index.js";

// Sub-clients (advanced)
export { ShortTermMemory } from "./short-term/index.js";
export { LongTermMemory } from "./long-term/index.js";
export { ReasoningMemory } from "./reasoning/index.js";
export { QueryConsole } from "./query/index.js";
export { AuthClient } from "./auth/index.js";
export { OntologyClient } from "./ontology/index.js";
export type {
  Ontology,
  OntologySummary,
  OntologyVersion,
  OntologyRecord,
  OntologyDocument,
  ActiveOntology,
  DomainInfo,
  EntityTypeDef,
  PropertyDef,
  RelationshipDef,
  CreateOntologyOptions,
  UpdateOntologyOptions,
  ImportOntologyOptions,
  OntologyImportResult,
  ImportWarning,
  OntologyDiff,
  EntityTypeDiff,
  EntityTypeChange,
  TypeRename,
  RelationshipDiff,
  ModeChange,
  MigrateOptions,
  MigrationSpec,
  TypeMapping,
  MigrationJob,
  PendingType,
  ListPendingTypesOptions,
} from "./ontology/index.js";
export { ReviewsClient } from "./reviews/index.js";
export type {
  ReviewAction,
  ReviewListStatus,
  ReviewBand,
  ReviewPairStatus,
  ReviewPair,
  ListReviewsOptions,
  ReviewPage,
  ReviewCounts,
  ReviewTypeConflict,
  ReviewConfidenceBucket,
  ReviewStats,
  DecideReviewOptions,
  ReviewDecision,
  ReopenedReview,
} from "./reviews/index.js";
export { SkillsClient } from "./skills/index.js";
export type {
  SkillScope,
  SkillScopeType,
  GenerateSkillOptions,
  SkillReviewDecision,
  ReviewSkillOptions,
  SkillVersionOptions,
  SkillEditOptions,
  ExtractSubprocedureOptions,
  SkillCapabilities,
  SkillRunStarted,
  GenerateSkillResult,
  ExtractSubprocedureResult,
  SkillSplitSuggestion,
  SkillRun,
  SkillSummary,
  SkillQualityFinding,
  Skill,
  SkillVersion,
  SkillGroundingRef,
  SkillStep,
  SkillDetail,
  ReviewSkillResult,
  PublishSkillResult,
  DeleteSkillResult,
  PublishedSkill,
  PublishedSkills,
  SkillVerification,
  SkillProvenanceSource,
  SkillClaimProvenance,
  SkillStepProvenance,
  SkillProvenance,
  SkillStaleEntry,
  SkillContradiction,
  SkillDriftReport,
  SkillRef,
  SkillUngroundedStep,
  SkillDriftedRef,
  SkillSourceRef,
  SkillOverlapGroup,
  SkillGovernance,
  SkillEditOp,
  SkillEditStep,
  SkillEditPreview,
} from "./skills/index.js";
export { WorkspaceClient } from "./workspace/index.js";
export type {
  Workspace,
  WorkspaceRole,
  CreateWorkspaceOptions,
  ProvisionOptions,
  ProvisionResult,
  WorkspaceArchive,
  WorkspaceMember,
  WorkspaceInvitation,
  InviteMemberInput,
  MemberInvite,
  DatabaseConfig,
  DatabaseConnection,
  DatabaseConnectionInput,
  DatabaseSwitch,
  DatabaseConnectionTest,
  ResolutionConfig,
  RelationsConfig,
} from "./workspace/index.js";

// Errors
export {
  MemoryError,
  ConnectionError,
  AuthenticationError,
  ForbiddenError,
  NotFoundError,
  NotSupportedError,
  ValidationError,
  TransportError,
  BadRequestError,
  InvalidLimitError,
  ConflictError,
  UnprocessableEntityError,
  ExternalDatabaseError,
  RateLimitError,
  ServiceUnavailableError,
} from "./errors.js";

// Observability
export type { Logger, LogEvent } from "./observability.js";

// Version
export { VERSION } from "./version.js";
