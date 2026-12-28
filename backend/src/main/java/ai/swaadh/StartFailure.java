package ai.swaadh;

import java.net.ConnectException;
import java.net.UnknownHostException;

/** One plain line saying why the app could not start, for the end of a host's log. */
final class StartFailure {
    private StartFailure() {}

    static String explain(Throwable failed) {
        Throwable root = failed;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String reason = root.getClass().getSimpleName() + ": " + root.getMessage();
        String text = String.valueOf(root.getMessage()).toLowerCase();
        String hint;
        if (root instanceof UnknownHostException) {
            hint = "The database host name in DATABASE_URL was not found. Copy the address from Neon again.";
        } else if (text.contains("password authentication failed") || text.contains("no password")) {
            hint = "The database refused the user name or password. Check DATABASE_URL (or DATABASE_USER and DATABASE_PASSWORD).";
        } else if (root instanceof ConnectException || text.contains("connection refused") || text.contains("connect timed out")) {
            hint = "The database could not be reached. Check the host in DATABASE_URL, and that the Neon project is running.";
        } else if (text.contains("does not exist") && text.contains("database")) {
            hint = "The database name at the end of DATABASE_URL does not exist. Neon's default is neondb.";
        } else if (text.contains("ssl")) {
            hint = "The database needs a secure connection: keep ?sslmode=require at the end of DATABASE_URL.";
        } else if (text.contains("development pins")) {
            hint = "Set KITCHEN_PIN and STAFF_PIN in the host's settings.";
        } else if (text.contains("driver claims to not accept") || text.contains("no suitable driver")) {
            hint = "DATABASE_URL is not a database address. Paste the address Neon shows (it starts with postgresql://).";
        } else {
            hint = "See the lines starting with \"Caused by\" above.";
        }
        return "\nSWAADH COULD NOT START: " + hint + "\n  Reason: " + reason;
    }
}
