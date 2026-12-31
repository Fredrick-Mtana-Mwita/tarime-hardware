/** Shows a Base32 key in groups of four so it can be typed into an authenticator app without mistakes. */
export function groupKey(key: string): string { return key.replace(/\s+/g, '').replace(/(.{4})(?=.)/g, '$1 ') }
/** Keeps only digits and at most six of them; pasted spaces or dashes from an authenticator app are ignored. */
export function digitsOnly(value: string): string { return value.replace(/\D/g, '').slice(0, 6) }
/** A phone opens the link only for the exact otpauth address the server generated. */
export function isAuthenticatorLink(value: string): boolean { return /^otpauth:\/\/totp\/Tarime%20Hardware:[a-z0-9._-]{3,60}\?secret=[A-Z2-7]{16,64}&issuer=Tarime%20Hardware&algorithm=SHA1&digits=6&period=30$/.test(value) }
