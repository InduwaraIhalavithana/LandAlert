package lk.warnings.account;

/** Sent inside the transaction that deletes an account, just before it goes, so that other features can clean up in the same transaction. */
public record AccountDeleted(long id) {}
