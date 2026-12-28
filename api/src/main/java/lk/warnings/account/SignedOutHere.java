package lk.warnings.account;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Someone pressed "Sign out" in this browser. Not sent when a session only runs out. */
public record SignedOutHere(long id, HttpServletRequest request, HttpServletResponse response) {}
