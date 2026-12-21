package sspu.jyl.paperreader.service.academic;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class OpenReviewTest {
  @Test
  void onlyPublicReviewAndAuthorReplies() throws Exception {
    var notes =
        new ObjectMapper()
            .readTree(
                """
[
{"id":"r","forum":"paper","readers":["everyone"],"invitations":["venue/-/Official_Review"],"content":{"summary":{"value":"visible"},"hidden":{"readers":["chairs"],"value":"private"}}},
{"id":"private","forum":"paper","readers":["chairs"],"invitations":["venue/-/Official_Review"],"content":{"summary":{"value":"secret"}}},
{"id":"wrong","forum":"other","readers":["everyone"],"invitations":["venue/-/Official_Review"],"content":{"summary":{"value":"wrong"}}},
{"id":"thread","replyto":"r","forum":"paper","readers":["everyone"],"signatures":["Reviewer"],"content":{"comment":{"value":"question"}}},
{"id":"response","replyto":"thread","forum":"paper","readers":["everyone"],"signatures":["paper/Authors"],"content":{"reply":{"value":"author reply"}}},
{"id":"deleted","replyto":"r","forum":"paper","ddate":12,"readers":["everyone"],"signatures":["paper/Authors"],"content":{"reply":{"value":"deleted"}}}
]
""");
    var results = OpenReview.reviews("paper", notes);
    assertEquals(1, results.size());
    assertEquals("summary · visible", results.get(0).text().strip());
    assertEquals(1, results.get(0).replies().size());
    assertEquals("response", results.get(0).replies().get(0).id());
  }
}
