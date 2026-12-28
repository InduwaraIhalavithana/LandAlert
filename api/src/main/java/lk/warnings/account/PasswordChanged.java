package lk.warnings.account;

/** Sent inside the transaction that saves a new password. Everything another person may have set up in the account must end with it. */
public record PasswordChanged(long id) {}
