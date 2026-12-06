package stau.metro.export;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static junit.framework.TestCase.assertEquals;
import static junit.framework.TestCase.assertNotNull;
import static junit.framework.TestCase.assertTrue;
import static junit.framework.TestCase.fail;

/// Checks a SARIF log against the rules of the SARIF 2.1.0 schema for the objects the [SarifExporter] writes: the
/// properties each object may have (the schema allows no others), those it must have, the types of their values and
/// their enumerations, the ranges of the numbers and the form of the URIs. Every object that the exporter does not
/// write fails the check, so a change of the exporter that strays outside these objects has to extend this too.
final class SarifChecks {

    // The properties of each object of the schema that the log may have, from the definitions of SARIF 2.1.0
    private static final Map<String, Set<String>> ALLOWED = Map.ofEntries(
            Map.entry("sarifLog", Set.of("$schema", "version", "runs", "inlineExternalProperties", "properties")),
            Map.entry("run", Set.of("tool", "invocations", "conversion", "language", "versionControlProvenance",
                    "originalUriBaseIds", "artifacts", "logicalLocations", "graphs", "results", "automationDetails",
                    "runAggregates", "baselineGuid", "redactionTokens", "defaultEncoding", "defaultSourceLanguage",
                    "newlineSequences", "columnKind", "externalPropertyFileReferences", "threadFlowLocations",
                    "taxonomies", "addresses", "translations", "policies", "webRequests", "webResponses",
                    "specialLocations", "properties")),
            Map.entry("tool", Set.of("driver", "extensions", "properties")),
            Map.entry("toolComponent", Set.of("guid", "name", "organization", "product", "productSuite",
                    "shortDescription", "fullDescription", "fullName", "version", "semanticVersion", "dottedQuadFileVersion",
                    "releaseDateUtc", "downloadUri", "informationUri", "globalMessageStrings", "notifications", "rules",
                    "taxa", "locations", "language", "contents", "isComprehensive", "localizedDataSemanticVersion",
                    "minimumRequiredLocalizedDataSemanticVersion", "associatedComponent", "translationMetadata",
                    "supportedTaxonomies", "properties")),
            Map.entry("reportingDescriptor", Set.of("id", "deprecatedIds", "guid", "deprecatedGuids", "name",
                    "deprecatedNames", "shortDescription", "fullDescription", "messageStrings",
                    "defaultConfiguration", "helpUri", "help", "relationships", "properties")),
            Map.entry("reportingConfiguration", Set.of("enabled", "level", "rank", "parameters", "properties")),
            Map.entry("multiformatMessageString", Set.of("text", "markdown", "properties")),
            Map.entry("message", Set.of("text", "markdown", "id", "arguments", "properties")),
            Map.entry("artifactLocation", Set.of("uri", "uriBaseId", "index", "description", "properties")),
            Map.entry("result", Set.of("ruleId", "ruleIndex", "rule", "kind", "level", "message", "analysisTarget",
                    "locations", "guid", "correlationGuid", "occurrenceCount", "partialFingerprints", "fingerprints",
                    "stacks", "codeFlows", "graphs", "graphTraversals", "relatedLocations", "suppressions",
                    "baselineState", "rank", "attachments", "hostedViewerUri", "workItemUris", "provenance", "fixes",
                    "taxa", "webRequest", "webResponse", "properties")),
            Map.entry("location", Set.of("id", "physicalLocation", "logicalLocations", "message", "annotations",
                    "relationships", "properties")),
            Map.entry("physicalLocation", Set.of("address", "artifactLocation", "region", "contextRegion",
                    "properties")),
            Map.entry("region", Set.of("startLine", "startColumn", "endLine", "endColumn", "charOffset",
                    "charLength", "byteOffset", "byteLength", "snippet", "message", "sourceLanguage", "properties")),
            Map.entry("logicalLocation", Set.of("name", "index", "fullyQualifiedName", "decoratedName",
                    "parentIndex", "kind", "properties")),
            Map.entry("suppression", Set.of("guid", "kind", "status", "justification", "location", "properties")));

    private static final Set<String> LEVELS = Set.of("none", "note", "warning", "error");
    private static final Set<String> SUPPRESSION_KINDS = Set.of("inSource", "external");
    private static final Set<String> SUPPRESSION_STATUSES = Set.of("accepted", "underReview", "rejected");
    // The kinds of logical locations the specification names
    private static final Set<String> LOGICAL_KINDS = Set.of("function", "member", "module", "namespace", "parameter",
            "package", "resource", "returnType", "type", "variable", "object", "array", "property", "value",
            "element", "text", "attribute", "comment", "declaration", "dtd", "processingInstruction");

    private SarifChecks() {
    }

    /// Fails unless the log keeps to the schema.
    static void assertValid(JsonObject log) {
        check("sarifLog", log, "version", "runs");
        assertEquals("version", "2.1.0", string(log, "version"));
        if (log.has("$schema")) {
            assertTrue("$schema", uri(string(log, "$schema")).isAbsolute());
        }
        final JsonArray runs = log.getAsJsonArray("runs");
        for (JsonElement run : runs) {
            run(run.getAsJsonObject());
        }
    }

    private static void run(JsonObject run) {
        check("run", run, "tool");
        final JsonObject tool = run.getAsJsonObject("tool");
        check("tool", tool, "driver");
        final JsonObject driver = tool.getAsJsonObject("driver");
        check("toolComponent", driver, "name");
        string(driver, "name");
        if (driver.has("informationUri")) {
            assertTrue("informationUri", uri(string(driver, "informationUri")).isAbsolute());
        }
        final JsonArray rules = driver.has("rules") ? driver.getAsJsonArray("rules") : new JsonArray();
        final Set<String> ids = new HashSet<>();
        for (JsonElement element : rules) {
            final JsonObject rule = element.getAsJsonObject();
            check("reportingDescriptor", rule, "id");
            assertTrue("duplicate rule " + rule, ids.add(string(rule, "id")));
            for (String name : List.of("shortDescription", "fullDescription", "help")) {
                if (rule.has(name)) {
                    check("multiformatMessageString", rule.getAsJsonObject(name), "text");
                    string(rule.getAsJsonObject(name), "text");
                }
            }
            if (rule.has("defaultConfiguration")) {
                final JsonObject configuration = rule.getAsJsonObject("defaultConfiguration");
                check("reportingConfiguration", configuration);
                level(configuration);
            }
            propertyBag(rule);
        }
        if (run.has("originalUriBaseIds")) {
            for (Map.Entry<String, JsonElement> base : run.getAsJsonObject("originalUriBaseIds").entrySet()) {
                final JsonObject location = base.getValue().getAsJsonObject();
                check("artifactLocation", location);
                if (location.has("uri")) {
                    assertTrue("a base URI ends in /", string(location, "uri").endsWith("/"));
                }
                if (location.has("description")) {
                    message(location.getAsJsonObject("description"));
                }
            }
        }
        if (run.has("results")) {
            for (JsonElement result : run.getAsJsonArray("results")) {
                result(result.getAsJsonObject(), rules);
            }
        }
        propertyBag(run);
    }

    private static void result(JsonObject result, JsonArray rules) {
        check("result", result, "message");
        message(result.getAsJsonObject("message"));
        level(result);
        if (result.has("ruleIndex")) {
            final int index = result.get("ruleIndex").getAsInt();
            assertTrue("ruleIndex", index >= -1);
            if (index >= 0) {
                assertTrue("ruleIndex in the rules", index < rules.size());
                if (result.has("ruleId")) {
                    assertEquals("the rule at ruleIndex", string(result, "ruleId"),
                            string(rules.get(index).getAsJsonObject(), "id"));
                }
            }
        }
        if (result.has("locations")) {
            for (JsonElement location : result.getAsJsonArray("locations")) {
                location(location.getAsJsonObject());
            }
        }
        if (result.has("suppressions")) {
            final Set<String> seen = new HashSet<>();
            for (JsonElement element : result.getAsJsonArray("suppressions")) {
                final JsonObject suppression = element.getAsJsonObject();
                check("suppression", suppression, "kind");
                assertTrue("unique suppressions", seen.add(suppression.toString()));
                assertTrue("kind " + suppression, SUPPRESSION_KINDS.contains(string(suppression, "kind")));
                if (suppression.has("status")) {
                    assertTrue("status " + suppression, SUPPRESSION_STATUSES.contains(string(suppression, "status")));
                }
                if (suppression.has("justification")) {
                    string(suppression, "justification");
                }
                propertyBag(suppression);
            }
        }
        if (result.has("partialFingerprints")) {
            for (Map.Entry<String, JsonElement> entry : result.getAsJsonObject("partialFingerprints").entrySet()) {
                assertTrue("fingerprint " + entry.getKey(), isString(entry.getValue()));
            }
        }
        propertyBag(result);
    }

    private static void location(JsonObject location) {
        check("location", location);
        if (location.has("physicalLocation")) {
            final JsonObject physical = location.getAsJsonObject("physicalLocation");
            check("physicalLocation", physical);
            assertTrue("a physical location needs a place", physical.has("artifactLocation")
                    || physical.has("address"));
            if (physical.has("artifactLocation")) {
                final JsonObject artifact = physical.getAsJsonObject("artifactLocation");
                check("artifactLocation", artifact);
                if (artifact.has("uri")) {
                    uri(string(artifact, "uri"));
                }
                if (artifact.has("uriBaseId")) {
                    string(artifact, "uriBaseId");
                }
            }
            if (physical.has("region")) {
                final JsonObject region = physical.getAsJsonObject("region");
                check("region", region);
                final int startLine = region.get("startLine").getAsInt();
                assertTrue("startLine", startLine >= 1);
                if (region.has("endLine")) {
                    assertTrue("endLine", region.get("endLine").getAsInt() >= startLine);
                }
            }
        }
        if (location.has("logicalLocations")) {
            for (JsonElement element : location.getAsJsonArray("logicalLocations")) {
                final JsonObject logical = element.getAsJsonObject();
                check("logicalLocation", logical);
                if (logical.has("kind")) {
                    assertTrue("kind " + logical, LOGICAL_KINDS.contains(string(logical, "kind")));
                }
            }
        }
    }

    private static void message(JsonObject message) {
        check("message", message);
        assertTrue("a message has text or an id", message.has("text") || message.has("id"));
    }

    private static void level(JsonObject object) {
        if (object.has("level")) {
            assertTrue("level " + object, LEVELS.contains(string(object, "level")));
        }
    }

    // A property bag is an object; its tags, if any, unique strings
    private static void propertyBag(JsonObject owner) {
        if (!owner.has("properties")) {
            return;
        }
        final JsonObject properties = owner.getAsJsonObject("properties");
        if (properties.has("tags")) {
            final Set<String> tags = new HashSet<>();
            for (JsonElement tag : properties.getAsJsonArray("tags")) {
                assertTrue("tag " + tag, isString(tag) && tags.add(tag.getAsString()));
            }
        }
    }

    // Only the properties of the definition, and the required ones
    private static void check(String definition, JsonObject object, String... required) {
        assertNotNull(definition, object);
        final Set<String> allowed = ALLOWED.get(definition);
        for (String name : object.keySet()) {
            if (!allowed.contains(name)) {
                fail(definition + " has no property " + name + ": " + object);
            }
        }
        for (String name : required) {
            assertTrue(definition + " needs " + name + ": " + object, object.has(name));
        }
    }

    private static String string(JsonObject object, String name) {
        final JsonElement value = object.get(name);
        assertTrue(name + " is a string in " + object, isString(value));
        return value.getAsString();
    }

    private static boolean isString(JsonElement value) {
        return value instanceof JsonPrimitive primitive && primitive.isString();
    }

    // A URI reference, as format "uri-reference" asks
    private static URI uri(String text) {
        try {
            return new URI(text);
        } catch (URISyntaxException e) {
            throw new AssertionError("Not a URI: " + text, e);
        }
    }
}
