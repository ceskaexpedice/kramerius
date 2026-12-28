package cz.incad.kramerius.rest.apiNew.client.v70;

import org.json.JSONObject;
import org.junit.Assert;
import org.junit.Test;

import java.util.List;

public class ResourceReferenceExtractorTest {

    private final ResourceReferenceExtractor extractor = new ResourceReferenceExtractor();

    @Test
    public void extractsReferencesFromWildcardPathSegments() {
        JSONObject json = new JSONObject("""
        {
          "pages": [
            {
              "content": {
                "cs": "pages/cs.html",
                "en": " pages/en.html "
              }
            }
          ],
          "other": {
            "content": {
              "cs": "ignored.html"
            }
          }
        }
        """);

        List<String> references = extractor.extractResourceReferences(
                json,
                List.of("/pages/content/*")
        );

        Assert.assertEquals(List.of("pages/cs.html", "pages/en.html"), references);
    }

    @Test
    public void ignoresArrayIndexesInJsonPaths() {
        JSONObject json = new JSONObject("""
        {
          "licenses": [
            {
              "messagePages": [
                {
                  "page": {
                    "cs": "licenses/message/cs.html"
                  }
                },
                {
                  "page": {
                    "en": "licenses/message/en.html"
                  }
                }
              ]
            }
          ]
        }
        """);

        List<String> references = extractor.extractResourceReferences(
                json,
                List.of("/licenses/messagePages/page/*")
        );

        Assert.assertEquals(
                List.of("licenses/message/cs.html", "licenses/message/en.html"),
                references);
    }

    @Test
    public void preservesOrderAndRemovesDuplicates() {
        JSONObject json = new JSONObject("""
        {
          "bar": {
            "logo": "logo.png"
          },
          "licenses": {
            "bar": {
              "logo": "logo.png"
            },
            "providedBy": {
              "imageUrl": "provider.png"
            }
          }
        }
        """);

        List<String> references = extractor.extractResourceReferences(
                json,
                List.of("/bar/logo", "/licenses/bar/logo", "/licenses/providedBy/imageUrl")
        );

        Assert.assertEquals(List.of("logo.png", "provider.png"), references);
    }

    @Test
    public void skipsBlankValuesAndNonMatchingPaths() {
        JSONObject json = new JSONObject("""
        {
          "bar": {
            "logo": "   ",
            "title": "not-a-resource.png"
          }
        }
        """);

        List<String> references = extractor.extractResourceReferences(
                json,
                List.of("/bar/logo")
        );

        Assert.assertTrue(references.isEmpty());
    }
}
