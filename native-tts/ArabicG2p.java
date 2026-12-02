package com.builder.htmlapp;

import java.util.ArrayList;
import java.util.List;

/* Small rule-based Arabic text to phoneme tokens for the Nabra model.
   The engine build has no text front end, so we give it tokens directly.
   Short vowels are guessed when the text has no tashkeel. */
public class ArabicG2p {

    private static String cons(char c) {
        switch (c) {
            case '\u0628': return "b";
            case '\u062a': return "t";
            case '\u062b': return "\u03b8";
            case '\u062c': return "\u02a4";
            case '\u062d': return "\u0127";
            case '\u062e': return "x";
            case '\u062f': return "d";
            case '\u0630': return "\u00f0";
            case '\u0631': return "r";
            case '\u0632': return "z";
            case '\u0633': return "s";
            case '\u0634': return "\u0283";
            case '\u0635': return "s";
            case '\u0636': return "d";
            case '\u0637': return "t";
            case '\u0638': return "\u00f0";
            case '\u0639': return "\u0295";
            case '\u063a': return "\u0263";
            case '\u0641': return "f";
            case '\u0642': return "q";
            case '\u0643': return "k";
            case '\u06a9': return "k";
            case '\u0644': return "l";
            case '\u0645': return "m";
            case '\u0646': return "n";
            case '\u0647': return "h";
            case '\u0648': return "w";
            case '\u064a': return "j";
            case '\u06cc': return "j";
            case '\u0649': return "j";
            case '\u0621': return "\u0294";
            case '\u0623': return "\u0294";
            case '\u0625': return "\u0294";
            case '\u0624': return "\u0294";
            case '\u0626': return "\u0294";
            case '\u0627': return "\u0294";
            case '\u0629': return "t";
            case '\u067e': return "p";
            case '\u06af': return "\u0261";
            case '\u0686': return "\u02a7";
            case '\u06a4': return "v";
            default: return null;
        }
    }

    private static boolean isSun(char c) {
        return "\u062a\u062b\u062f\u0630\u0631\u0632\u0633\u0634\u0635\u0636\u0637\u0638\u0644\u0646".indexOf(c) >= 0;
    }

    private static boolean isLetter(char c) { return cons(c) != null; }

    private static boolean isMark(char c) {
        return (c >= '\u064b' && c <= '\u0652') || c == '\u0670';
    }

    private static void addVowel(List<String> out, char v, boolean longV) {
        String s = v == 'a' ? "a" : (v == 'i' ? "i" : "u");
        out.add(s);
        if (longV) { out.add("\u02d0"); }
    }

    private static void word(String w, List<String> out) {
        int cap = w.length();
        char[] base = new char[cap];
        char[] vow = new char[cap];
        boolean[] shad = new boolean[cap];
        boolean[] suk = new boolean[cap];
        int n = 0;
        for (int i = 0; i < w.length(); i++) {
            char c = w.charAt(i);
            if (c == '\u0640') { continue; }
            if (isMark(c)) {
                if (n == 0) { continue; }
                int k = n - 1;
                if (c == '\u064e') { vow[k] = 'a'; }
                else if (c == '\u064f') { vow[k] = 'u'; }
                else if (c == '\u0650') { vow[k] = 'i'; }
                else if (c == '\u064b') { vow[k] = 'A'; }
                else if (c == '\u064c') { vow[k] = 'U'; }
                else if (c == '\u064d') { vow[k] = 'I'; }
                else if (c == '\u0651') { shad[k] = true; }
                else if (c == '\u0652') { suk[k] = true; }
                else if (c == '\u0670') { vow[k] = 'a'; }
                continue;
            }
            if (!isLetter(c)) { continue; }
            base[n] = c; n++;
        }
        if (n == 0) { return; }
        boolean[] skip = new boolean[n];
        boolean[] gem = new boolean[n];
        boolean[] forceA = new boolean[n];
        int p = -1;
        if (n >= 3 && base[0] == '\u0627' && base[1] == '\u0644' && vow[0] == 0 && vow[1] == 0) { p = 0; }
        else if (n >= 4 && base[1] == '\u0627' && base[2] == '\u0644' && vow[1] == 0 && vow[2] == 0
                 && "\u0648\u0628\u0641\u0643".indexOf(base[0]) >= 0 && vow[0] == 0) { p = 1; }
        if (p >= 0) {
            if (p == 0) { out.add("\u0294"); out.add("a"); skip[0] = true; }
            else { forceA[0] = true; skip[1] = true; }
            if (isSun(base[p + 2])) { skip[p + 1] = true; gem[p + 2] = true; }
            else { out.add(null); out.remove(out.size() - 1); }
        }
        for (int k = 0; k < n; k++) {
            if (skip[k]) {
                if (p >= 0 && k == p + 1 && !skip[p + 1]) { }
                continue;
            }
            char ch = base[k];
            boolean last = (k == n - 1);
            if (ch == '\u0627' && k > 0) { continue; }
            if (ch == '\u0649' && k > 0) { continue; }
            boolean alefStart = (ch == '\u0627' && k == 0);
            String c = cons(ch);
            char v = vow[k];
            if (alefStart) { if (v == 0) { v = 'a'; } }
            if (ch == '\u0625' && v == 0) { v = 'i'; }
            if (ch == '\u0623' && v == 0) { v = 'a'; }
            if (ch == '\u0624' && v == 0) { v = 'u'; }
            if (ch == '\u0626' && v == 0) { v = 'i'; }
            if (ch == '\u0629' && last && v == 0) {
                String pt = out.size() > 0 ? out.get(out.size() - 1) : "";
                if (!(pt.equals("a") || pt.equals("i") || pt.equals("u") || pt.equals("\u02d0"))) { out.add("a"); }
                continue;
            }
            if (ch == '\u0649' && k == 0) { out.add("a"); out.add("\u02d0"); continue; }
            out.add(c);
            if (shad[k] || gem[k]) { out.add("\u02d0"); }
            if (suk[k]) { continue; }
            int nk = k + 1;
            while (nk < n && skip[nk]) { nk++; }
            char nx = nk < n ? base[nk] : 0;
            boolean nxPlain = nk < n && vow[nk] == 0 && !shad[nk];
            if (v == 'A' || v == 'I' || v == 'U') {
                addVowel(out, v == 'A' ? 'a' : (v == 'I' ? 'i' : 'u'), false);
                out.add("n");
                if (v == 'A' && nk < n && nx == '\u0627' && nxPlain) { skip[nk] = true; }
                continue;
            }
            if (forceA[k] && v == 0) { v = 'a'; }
            if (v == 0) {
                if (nxPlain && (nx == '\u0627' || nx == '\u0649')) { addVowel(out, 'a', true); skip[nk] = true; continue; }
                if (nxPlain && nx == '\u0648' && nk > k) { addVowel(out, 'u', true); skip[nk] = true; continue; }
                if (nxPlain && (nx == '\u064a' || nx == '\u06cc')) { addVowel(out, 'i', true); skip[nk] = true; continue; }
                if (last) { continue; }
                addVowel(out, 'a', false);
            } else {
                boolean lg = false;
                if (nxPlain && v == 'a' && (nx == '\u0627' || nx == '\u0649')) { lg = true; skip[nk] = true; }
                else if (nxPlain && v == 'u' && nx == '\u0648') { lg = true; skip[nk] = true; }
                else if (nxPlain && v == 'i' && (nx == '\u064a' || nx == '\u06cc')) { lg = true; skip[nk] = true; }
                addVowel(out, v, lg);
            }
        }
    }

    public static List<String> toTokens(String text) {
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        boolean pendingSpace = false;
        for (int i = 0; i <= text.length(); i++) {
            char c = i < text.length() ? text.charAt(i) : ' ';
            boolean arabic = isLetter(c) || isMark(c) || c == '\u0640';
            if (arabic) { cur.append(c); continue; }
            if (cur.length() > 0) {
                if (pendingSpace && out.size() > 0) { out.add(" "); }
                word(cur.toString(), out);
                cur.setLength(0);
                pendingSpace = false;
            }
            String punct = null;
            if (c == '\u060c' || c == ',') { punct = ","; }
            else if (c == '.' || c == '\n') { punct = "."; }
            else if (c == '\u061f' || c == '?') { punct = "?"; }
            else if (c == '!') { punct = "!"; }
            else if (c == '\u061b' || c == ';') { punct = ";"; }
            else if (c == ':') { punct = ":"; }
            if (punct != null) {
                if (out.size() > 0 && !" ".equals(out.get(out.size() - 1))) { out.add(punct); }
                pendingSpace = true;
            } else if (c == ' ' || c == '\t') {
                pendingSpace = true;
            }
        }
        return out;
    }

    public static void main(String[] args) throws Exception {
        java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(System.in, "UTF-8"));
        java.io.PrintStream ps = new java.io.PrintStream(System.out, true, "UTF-8");
        String line;
        while ((line = r.readLine()) != null) {
            StringBuilder sb = new StringBuilder();
            for (String t : toTokens(line)) { if (sb.length() > 0) { sb.append('|'); } sb.append(t); }
            ps.println(sb.toString());
        }
    }
}
