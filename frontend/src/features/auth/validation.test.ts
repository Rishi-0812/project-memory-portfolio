import { describe, expect, it } from "vitest";
import { passwordProblem, validEmail, verificationTokenFromHash } from "./validation";

describe("auth input rules", () => {
  it("rejects invalid emails and passwords outside the backend limits", () => {
    expect(validEmail("person@example.test")).toBe(true);
    expect(validEmail("not-an-email")).toBe(false);
    expect(passwordProblem("short")).toMatch(/15/);
    expect(passwordProblem("é".repeat(40))).toMatch(/72 UTF-8 bytes/);
    expect(passwordProblem("a".repeat(15))).toBeNull();
  });

  it("accepts only a 43-character URL-safe verification token", () => {
    expect(verificationTokenFromHash(`#token=${"a".repeat(43)}`)).toBe("a".repeat(43));
    expect(verificationTokenFromHash("#token=bad" )).toBeNull();
    expect(verificationTokenFromHash("#other=value")).toBeNull();
  });
});
