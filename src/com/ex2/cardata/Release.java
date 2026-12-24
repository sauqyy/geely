package com.ex2.cardata;

import java.io.IOException;
import java.io.StringReader;
import java.util.Properties;

/** What update.txt in the GitHub repository says about the newest version. */
public final class Release {
    public static final String BASE = "https://raw.githubusercontent.com/sauqyy/geely/main/";
    public final int code;
    public final String name, sha256;

    private Release(int code, String name, String sha256) { this.code = code; this.name = name; this.sha256 = sha256; }

    /** Throws when the text is not a complete, sensible description. */
    public static Release parse(String text) throws IOException {
        try {
            Properties p = new Properties();
            p.load(new StringReader(text));
            int code = Integer.parseInt(p.getProperty("version", "").trim());
            String name = p.getProperty("name", "").trim(), sha = p.getProperty("sha256", "").trim().toLowerCase(java.util.Locale.US);
            if (code < 1 || !name.matches("[0-9.]{1,10}") || !sha.matches("[0-9a-f]{64}")) throw new IOException("incomplete");
            return new Release(code, name, sha);
        } catch (IllegalArgumentException e) { throw new IOException("unreadable", e); }
    }
}
