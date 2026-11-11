# Java Conformance Server

The vocabulary of the TCK bridge protocol as the Java conformance server speaks it. It is kept apart from the [Agent Memory client language](../GLOSSARY.md); where a term here relies on a client concept, it names that concept explicitly.

## Language

**Bridge Method**:
An operation of the TCK bridge protocol, named after the TCK adapter method it carries, such as `add_message`.
_Avoid_: Endpoint, route

**Session**:
A caller-chosen name under which the TCK groups messages. It is bound to one Conversation, whose UUID is derived from the name and is the bridge session ID; clearing a Session deletes that Conversation, and its next message starts it again.
_Avoid_: Conversation (a Session is a name, not the persisted container it is bound to)

**Trace**:
A TCK unit of reasoning with its own identity, started for one task within a Session, built from steps, and completed with an outcome. The client's Reasoning Trace.
_Avoid_: Conversation Trace (the client's history of one Conversation's Agent Steps)

## Progress

**Client Gap**:
A value inside a Bridge Method that the Java client cannot carry yet, such as non-string message metadata. The server answers it with HTTP 501 naming the gap, and the TCK reports the scenario as failed.
_Avoid_: Unsupported (it hides that the gap is in the client)
