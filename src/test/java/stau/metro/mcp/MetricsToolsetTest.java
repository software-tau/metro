package stau.metro.mcp;

import com.intellij.ide.plugins.IdeaPluginDescriptor;
import com.intellij.mcpserver.McpTool;
import com.intellij.mcpserver.McpToolDescriptor;
import com.intellij.mcpserver.McpToolset;
import com.intellij.mcpserver.impl.ReflectionToolsProvider;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import kotlin.Unit;
import kotlinx.serialization.json.JsonElement;
import kotlinx.serialization.json.JsonObject;
import org.jetbrains.annotations.NotNull;
import stau.metro.ai.AssistantTools;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/// The tools as the MCP server of the IDE finds them, by reflection over a class in Java: their names, which the
/// prompts mention, their arguments and what they say of themselves.
public class MetricsToolsetTest extends BasePlatformTestCase {

    private static Map<String, McpToolDescriptor> tools() {
        return new ReflectionToolsProvider().getTools().stream().map(McpTool::getDescriptor)
                .filter(each -> each.getFullyQualifiedName().startsWith(MetricsToolset.class.getName()))
                .collect(Collectors.toMap(McpToolDescriptor::getName, Function.identity()));
    }

    private static @NotNull String textOf(JsonObject object, String name) {
        return Objects.requireNonNull(object.get(name), name).toString().replace("\"", "");
    }

    public void testTheModuleRegistersTheTools() {
        final List<String> registered = new ArrayList<>();
        McpToolset.Companion.getEP().processWithPluginDescriptor((toolset, plugin) -> {
            if (toolset instanceof MetricsToolset) {
                registered.add(((IdeaPluginDescriptor) plugin).getDescriptorPath());
            }
            return Unit.INSTANCE;
        });
        assertEquals(List.of("stau.metro.mcp.xml"), registered);
        assertTrue(AssistantTools.areLoaded());
        assertFalse(new MetricsToolset().isExperimental());
    }

    public void testTheNamesAndTheArgumentsOfTheTools() {
        final Map<String, McpToolDescriptor> tools = tools();
        assertEquals(Map.of(AssistantTools.FILE_METRICS, Map.of("filePath", "string"),
                AssistantTools.HOT_SPOTS, Map.of("path", "string", "severity", "string", "limit", "integer"),
                AssistantTools.EXPLANATION, Map.of("metric", "string")),
                tools.values().stream().collect(Collectors.toMap(McpToolDescriptor::getName,
                        MetricsToolsetTest::arguments)));
    }

    // The type of each argument, all of them described; the project is that of the server
    private static Map<String, String> arguments(McpToolDescriptor tool) {
        final Map<String, JsonElement> properties = tool.getInputSchema().getPropertiesSchema();
        return properties.entrySet().stream().filter(property -> !property.getKey().equals("projectPath"))
                .collect(Collectors.toMap(Map.Entry::getKey, property -> {
                    final JsonObject schema = (JsonObject) property.getValue();
                    assertFalse(property.getKey(), textOf(schema, "description").isBlank());
                    return textOf(schema, "type");
                }));
    }

    public void testTheToolsOnlyRead() {
        for (final McpToolDescriptor tool : tools().values()) {
            final var hints = Objects.requireNonNull(tool.getAnnotations(), tool.getName());
            assertEquals(tool.getName(), Boolean.TRUE, hints.getReadOnlyHint());
            assertEquals(tool.getName(), Boolean.FALSE, hints.getDestructiveHint());
            assertEquals(tool.getName(), Boolean.FALSE, hints.getOpenWorldHint());
            assertFalse(tool.getName(), tool.getDescription().isBlank());
            // no line break in the middle of a sentence
            assertTrue(tool.getDescription(), tool.getDescription().lines().allMatch(line -> line.endsWith(".")));
        }
    }
}
