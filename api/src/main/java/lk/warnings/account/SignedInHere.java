package lk.warnings.account;

import jakarta.servlet.http.HttpServletRequest;

/** Someone has just signed in or up in this browser, so what it still holds of another person can go. */
public record SignedInHere(long id, HttpServletRequest request) {}
