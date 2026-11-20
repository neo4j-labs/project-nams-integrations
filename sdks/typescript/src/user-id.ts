import { ValidationError } from "./errors.js";

/** NAMS reads an empty userId as no user at all, which widens a read to every user's memory. */
export function userParam(method: string, userId: string | undefined): string | undefined {
  if (userId !== undefined && userId.trim() === "") throw new ValidationError(`${method}: userId must not be blank`);
  return userId;
}
