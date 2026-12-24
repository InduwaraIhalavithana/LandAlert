package warnings;

import org.w3c.dom.*;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads Met Department warnings: the RSS list and the CAP files (1.1 and 1.2). */
public final class Cap {
    public enum State { NOT_YET, ACTIVE, EXPIRED, CANCELS_OTHERS, NOT_REAL }

    /** feedId is the last part of the link. It is the same in all three languages, so it joins them. */
    public record Item(String feedId, String link, String title) {}

    public record Alert(String identifier, String sender, OffsetDateTime sent, String status, String msgType,
                        List<String> replaces, String language, String event, String headline, String description,
                        String instruction, String severity, OffsetDateTime onset, OffsetDateTime expires,
                        List<String> districts, List<String> divisions, List<String> polygons) {
        public State state(Instant now) {
            if (!"Actual".equals(status)) return State.NOT_REAL;   // Test, Exercise, Draft, System: never shown
            if ("Cancel".equals(msgType)) return State.CANCELS_OTHERS;
            if (expires != null && !expires.toInstant().isAfter(now)) return State.EXPIRED;
            return onset != null && onset.toInstant().isAfter(now) ? State.NOT_YET : State.ACTIVE;
        }
    }

    public static List<Item> readRss(byte[] xml) throws Exception {
        List<Item> out = new ArrayList<>();
        Element root = root(xml);
        if (!"rss".equals(root.getLocalName())) throw new IllegalArgumentException("Not an RSS feed: " + root.getLocalName());
        for (Element i : all(root, "item")) {
            String link = need(i, "link");
            out.add(new Item(link.replaceAll(".*/|\\.xml$", ""), link, text(i, "title")));
        }
        return out;
    }

    public static Alert read(byte[] xml) throws Exception {
        Element a = root(xml);
        if (!"alert".equals(a.getLocalName()) || !String.valueOf(a.getNamespaceURI()).matches("urn:oasis:names:tc:emergency:cap:1\\.[12]"))
            throw new IllegalArgumentException("Not a CAP 1.1 or 1.2 alert");
        Element info = all(a, "info").stream().findFirst().orElseThrow(() -> new IllegalArgumentException("Alert without info"));
        List<String> replaces = new ArrayList<>();
        String refs = text(a, "references");
        if (refs != null) for (String r : refs.split("\\s+")) {   // each one is "sender,identifier,sent"
            String[] p = r.split(",");
            if (p.length != 3) throw new IllegalArgumentException("Bad reference: " + r);
            replaces.add(p[1]);
        }
        List<String> districts = new ArrayList<>(), divisions = new ArrayList<>(), polygons = new ArrayList<>();
        for (Element area : all(info, "area")) {
            area(need(area, "areaDesc"), districts, divisions);
            all(area, "polygon").forEach(p -> polygons.add(p.getTextContent().trim()));
        }
        return new Alert(need(a, "identifier"), need(a, "sender"), OffsetDateTime.parse(need(a, "sent")), need(a, "status"),
            need(a, "msgType"), replaces, text(info, "language"), need(info, "event"), text(info, "headline"),
            text(info, "description"), text(info, "instruction"), need(info, "severity"), time(info, "onset"),
            time(info, "expires"), districts, divisions, polygons);
    }

    private static final Pattern AREA = Pattern.compile("(?s)(?:Districts?\\s*:(.*?))?(?:Divisional\\s+Secretariats?\\s*:(.*))?");

    /** Text we cannot split is kept whole as a division name, so it shows up as "not matched" and not as nothing. */
    private static void area(String desc, List<String> districts, List<String> divisions) {
        Matcher m = AREA.matcher(desc.trim());
        boolean known = m.matches() && (m.group(1) != null || m.group(2) != null);
        split(known ? m.group(1) : null, districts);
        split(known ? m.group(2) : desc, divisions);
    }

    private static void split(String s, List<String> out) {
        if (s != null) Arrays.stream(s.split("[,;\\n]")).map(String::trim).filter(x -> !x.isEmpty()).forEach(out::add);
    }

    private static Element root(byte[] xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setNamespaceAware(true);
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);   // no outside files, no entity bombs
        var b = f.newDocumentBuilder();
        b.setErrorHandler(null);
        return b.parse(new ByteArrayInputStream(xml)).getDocumentElement();
    }

    private static List<Element> all(Element e, String name) {
        NodeList n = e.getElementsByTagNameNS("*", name);
        List<Element> out = new ArrayList<>();
        for (int i = 0; i < n.getLength(); i++) out.add((Element) n.item(i));
        return out;
    }

    private static String text(Element e, String name) {
        return all(e, name).stream().map(x -> x.getTextContent().trim()).filter(x -> !x.isEmpty()).findFirst().orElse(null);
    }

    private static String need(Element e, String name) {
        String s = text(e, name);
        if (s == null) throw new IllegalArgumentException("Missing " + name);
        return s;
    }

    private static OffsetDateTime time(Element e, String name) {
        String s = text(e, name);
        return s == null ? null : OffsetDateTime.parse(s);
    }
}
