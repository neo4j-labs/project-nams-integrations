package com.neo4jlabs.nams.skill;

/**
 * A published Skill of the discovery manifest, as its served version.
 *
 * @param name its name
 * @param type {@code skill-md}
 * @param description its description
 * @param version its version number
 * @param digest its digest
 * @param procedureFormat {@code graph} or {@code prose}
 * @param attested whether it was signed at publish time
 * @param downloadUrl the path of its download
 * @param explainUrl the path of its provenance
 */
public record PublishedSkill(
        String name,
        String type,
        String description,
        String version,
        String digest,
        String procedureFormat,
        boolean attested,
        String downloadUrl,
        String explainUrl) {}
