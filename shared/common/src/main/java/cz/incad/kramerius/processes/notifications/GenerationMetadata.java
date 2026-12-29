package cz.incad.kramerius.processes.notifications;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Bibliographic values shared by generated-PDF notifications and status pages. */
public final class GenerationMetadata {

    private GenerationMetadata() {
    }

    public static JSONObject fromSolrResponse(JSONObject response, String pid) {
        JSONObject doc = null;
        JSONObject result = response != null ? response.optJSONObject("response") : null;
        JSONArray docs = result != null ? result.optJSONArray("docs") : null;
        if (docs != null && docs.length() > 0) {
            doc = docs.optJSONObject(0);
        } else if (response != null && response.has("pid")) {
            // SolrAccess.getJSONSolrDataByPid returns the first document directly.
            doc = response;
        }

        if (doc == null) {
            return new JSONObject().put("title", pid != null ? pid : "");
        }

        String title = firstNonEmpty(doc.optString("root.title", ""), firstValue(doc.opt("titles.search")), pid);
        return new JSONObject()
                .put("title", title)
                .put("author", joinedValues(doc.opt("authors")))
                .put("publisher", joinedValues(doc.opt("publishers.search")))
                .put("publicationPlace", joinedValues(doc.opt("publication_places.search")))
                .put("year", firstNonEmpty(doc.optString("date.str", ""), doc.optString("rok", "")));
    }

    public static boolean hasDisplayableValues(JSONObject metadata, String pid) {
        if (metadata == null) return false;
        if (!metadata.optString("title", "").equals(pid)) return true;
        return !metadata.optString("author", "").isEmpty()
                || !metadata.optString("publisher", "").isEmpty()
                || !metadata.optString("publicationPlace", "").isEmpty()
                || !metadata.optString("year", "").isEmpty();
    }

    private static String joinedValues(Object value) {
        if (value instanceof JSONArray) {
            JSONArray values = (JSONArray) value;
            List<String> result = new ArrayList<String>();
            for (int i = 0; i < values.length(); i++) {
                String item = values.optString(i, "").trim();
                if (!item.isEmpty() && !result.contains(item)) result.add(item);
            }
            return String.join(", ", result);
        }
        return value != null && value != JSONObject.NULL ? value.toString() : "";
    }

    private static String firstValue(Object value) {
        if (value instanceof JSONArray) return ((JSONArray) value).optString(0, "");
        return value != null && value != JSONObject.NULL ? value.toString() : "";
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) return value;
        }
        return "";
    }
}
