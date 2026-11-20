# Agent Memory

The shared language for memory capabilities exercised by the Agent Memory TCK and its language clients.

## Language

**Conversation**:
A remotely persisted container with a stable identity that scopes the ordered messages, derived memory, and reasoning records belonging to one ongoing interaction with an agent. It may optionally be associated with a known user when created.
_Avoid_: Session

**Conversation Context**:
A structured view of a conversation's reflections, observations, and recent messages, suitable for supplying memory to an agent. All three collections are present but may be empty.

**Entity**:
A named piece of knowledge discovered or stored in the knowledge graph. Its type is an open, service-provided classification rather than a fixed client vocabulary.

**User Memory**:
Everything stored for one known user: the Conversations created for them, with everything those Conversations own, and the Entities in that user's memory. Shared Entities extracted from their Conversations are not part of it.

**Exchange**:
An ordered user message and assistant response belonging to the same conversational turn. Each message in an exchange is persisted exactly once, even when the first exchange is anchored through separate writes.
_Avoid_: Turn

**Agent Step**:
A persisted account of reasoning, action, and an optional result within a Conversation. It has a stable identity and groups the Tool Calls made while carrying out that action. Over REST it can be recorded under a Reasoning Trace of its Conversation, as that trace's next step.
_Avoid_: Reasoning Step (a step of a Reasoning Trace)

**Reasoning**:
Application-supplied trace content describing the thought process associated with an Agent Step. The core memory client treats it as opaque content and does not obtain it directly from a model.

**Tool Call**:
A recorded invocation of a tool within an Agent Step or a Reasoning Step, including opaque string input, optional opaque string output, completion status, optional duration, and an optional error.

**Conversation Trace**:
The structured history of Agent Steps and their Tool Calls belonging to a Conversation.
_Avoid_: Reasoning Trace

**Agent Step Explanation**:
A detailed view of an Agent Step containing its recorded Tool Calls and the Entities it influenced.
_Avoid_: Decision Explanation

**Reasoning Trace**:
A TCK unit of reasoning with its own identity, started for one task within a TCK Session, built from Reasoning Steps, and completed with an outcome.

**Reasoning Step**:
One numbered step of a Reasoning Trace, with an optional thought, action, and observation, and its Tool Calls.

**Ontology**:
The typed, versioned schema of entity types and relationship types that the hosted service's extraction validates against. Each change stores an immutable version, and one version is active in a workspace.

**Skill**:
A procedure that the service distills from a workspace's memory and grounds in the Agent Steps, Tool Calls, Messages and Entities it came from. Each distillation adds a version, which a person approves or rejects before it can be published as an agentskills.io package.

**User Token**:
A credential that a signed-in person holds, as the console does: an access token of the deployment's identity provider, or a NAMS access token. Most workspace administration needs one, and the service refuses an API key there.

**Preference** and **Fact**:
A user preference with its category, and a subject, predicate, and object triple. The TCK stores them; the hosted service has neither, so they exist only on the bridge transport.
