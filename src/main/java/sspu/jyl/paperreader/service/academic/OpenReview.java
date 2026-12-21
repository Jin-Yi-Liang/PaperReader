package sspu.jyl.paperreader.service.academic;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

/** Public forum data only. Unsigned anonymous comments are not author replies. */
final class OpenReview {
  record Reply(String id, String text) {}

  record Review(String id, String text, List<Reply> replies) {}

  static boolean publicNote(JsonNode n) {
    return !n.hasNonNull("ddate")
        && n.path("readers").isArray()
        && n.path("readers").size() == 1
        && "everyone".equals(n.at("/readers/0").asText());
  }

  static boolean submission(JsonNode n) {
    return publicNote(n)
        && n.hasNonNull("id")
        && n.path("id").equals(n.path("forum"))
        && n.path("invitations").toString().toLowerCase(Locale.ROOT).contains("/submission");
  }

  static String body(JsonNode n) {
    StringBuilder b = new StringBuilder();
    n.path("content")
        .fields()
        .forEachRemaining(
            e -> {
              var field = e.getValue();
              if (field.has("readers") && !publicNote(field)) return;
              String text = field.path("value").asText("");
              if (!text.isBlank()) b.append(e.getKey()).append(" · ").append(text).append("\n");
            });
    return b.toString();
  }

  static List<Review> reviews(String forum, JsonNode notes) {
    Map<String, Review> reviews = new LinkedHashMap<>();
    Map<String, String> parents = new HashMap<>();
    for (var a : notes) {
      if (!publicNote(a) || !forum.equals(a.path("forum").asText())) continue;
      String id = a.path("id").asText();
      parents.put(id, a.path("replyto").asText());
      String type = a.path("invitations").toString().toLowerCase(Locale.ROOT);
      if (!(type.contains("official_review")
          || type.contains("decision")
          || type.contains("meta_review"))) continue;
      String text = body(a);
      if (!text.isBlank()) reviews.put(id, new Review(id, text, new ArrayList<>()));
    }
    for (var a : notes) {
      if (!publicNote(a)
          || !forum.equals(a.path("forum").asText())
          || !a.path("signatures").toString().contains("/Authors")) continue;
      String cursor = a.path("replyto").asText();
      Set<String> seen = new HashSet<>();
      while (cursor != null && seen.add(cursor) && !reviews.containsKey(cursor))
        cursor = parents.get(cursor);
      if (cursor != null && reviews.containsKey(cursor) && !body(a).isBlank())
        reviews.get(cursor).replies.add(new Reply(a.path("id").asText(), body(a)));
    }
    return List.copyOf(reviews.values());
  }
}
