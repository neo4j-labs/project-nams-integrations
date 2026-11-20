import { ValidationError } from "./errors.js";

/** Metadata holds strings only, as NAMS stores it: any other value is refused before any request. */
export function requireStringMetadata(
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
