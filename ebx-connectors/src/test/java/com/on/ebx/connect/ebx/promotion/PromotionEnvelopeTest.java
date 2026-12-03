package com.on.ebx.connect.ebx.promotion;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.on.ebx.connect.core.Json;
import com.on.ebx.connect.ebx.ConfigPromotion;

/** The promotion file (docs/PROMOTION.md): import order, sections, dependencies across modules, fingerprints of items. */
public final class PromotionEnvelopeTest
{
	private PromotionEnvelopeTest() { }

	public static void main(final String[] pArgs) throws Exception
	{
		// import order: Connectors, Data Catalog, Layout Designer, then the others by name
		check(PromotionEnvelope.order(Arrays.asList("zz-other", "ebx-layout-designer", "aa-other", "ebx-connectors", "ebx-data-catalog"))
			.equals(Arrays.asList("ebx-connectors", "ebx-data-catalog", "ebx-layout-designer", "aa-other", "zz-other")), "import order");

		// a file is built in import order and read back the same way
		final Map<String, JsonNode> sections = new LinkedHashMap<String, JsonNode>();
		sections.put("ebx-layout-designer", Json.parse("{\"module\":\"ebx-layout-designer\",\"items\":[]}"));
		sections.put("ebx-connectors", Json.parse("{\"module\":\"ebx-connectors\",\"items\":[]}"));
		final ObjectNode file = PromotionEnvelope.build(sections, "2026-12-03T17:00:00");
		check(PromotionEnvelope.FORMAT.equals(file.path("format").asText()) && file.path("version").asInt() == 1, "format and version: " + file);
		check("ebx-connectors".equals(file.path("sections").path(0).path("module").asText()), "Connectors first in the file");
		final Map<String, JsonNode> read = PromotionEnvelope.sections(Json.parse(Json.write(file)));
		check(read != null && read.keySet().equals(new LinkedHashSet<String>(Arrays.asList("ebx-connectors", "ebx-layout-designer"))), "sections read back: " + read);

		// a file of the Connectors-only export of 1.6 is the Connectors section
		final Map<String, JsonNode> legacy = PromotionEnvelope.sections(Json.parse("{\"format\":\"ebx-connectors-config\",\"version\":1,\"connectors\":[],\"mappings\":[]}"));
		check(legacy != null && legacy.size() == 1 && legacy.containsKey("ebx-connectors"), "legacy file: " + legacy);
		check(PromotionEnvelope.sections(Json.parse("{\"format\":\"something else\"}")) == null, "another document is not a file");
		check(PromotionEnvelope.sections(Json.parse("[1,2]")) == null, "an array is not a file");

		// dependencies, transitively and across modules; an unknown one is reported, not invented
		final Map<String, JsonNode> inventories = new LinkedHashMap<String, JsonNode>();
		inventories.put("ebx-connectors", Json.parse("{\"items\":["
			+ "{\"kind\":\"connection\",\"key\":\"GLEIF\"},"
			+ "{\"kind\":\"flow\",\"key\":\"Companies from GLEIF\",\"parent\":{\"kind\":\"connection\",\"key\":\"GLEIF\"},"
			+ " \"dependsOn\":[{\"module\":\"ebx-connectors\",\"kind\":\"connection\",\"key\":\"GLEIF\"}]}]}"));
		inventories.put("ebx-data-catalog", Json.parse("{\"items\":["
			+ "{\"kind\":\"source\",\"key\":\"COMPANIES\",\"dependsOn\":["
			+ "  {\"module\":\"ebx-connectors\",\"kind\":\"flow\",\"key\":\"Companies from GLEIF\"},"
			+ "  {\"module\":\"ebx-connectors\",\"kind\":\"flow\",\"key\":\"Not here\"}]}]}"));
		final Set<String> unknown = new LinkedHashSet<String>();
		final Set<String> all = PromotionEnvelope.withDependencies(Arrays.asList(PromotionEnvelope.ref("ebx-data-catalog", "source", "COMPANIES")), inventories, unknown);
		check(all.size() == 3 && all.contains(PromotionEnvelope.ref("ebx-connectors", "connection", "GLEIF"))
			&& all.contains(PromotionEnvelope.ref("ebx-connectors", "flow", "Companies from GLEIF")), "source + its flow + the flow's connection: " + all);
		check(all.iterator().next().equals(PromotionEnvelope.ref("ebx-data-catalog", "source", "COMPANIES")), "the chosen item first");
		check(unknown.size() == 1 && unknown.iterator().next().contains("Not here"), "unknown dependency reported: " + unknown);

		// references grouped by module, the module's own order kept
		final Map<String, ArrayNode> byModule = PromotionEnvelope.byModule(all);
		check(byModule.get("ebx-connectors").size() == 2 && byModule.get("ebx-data-catalog").size() == 1, "by module: " + byModule);
		check("flow".equals(byModule.get("ebx-connectors").path(0).path("kind").asText()), "kind and key carried: " + byModule.get("ebx-connectors"));

		// a key may hold any character but the separator
		final String ref = PromotionEnvelope.ref("ebx-layout-designer", "form", "urn:ebx:publication:P|/root/T");
		check(ref.split("\u0000", 3)[2].equals("urn:ebx:publication:P|/root/T"), "key with | and / kept");

		// fingerprints: key order and ids do not count, a value does
		final JsonNode a = Json.parse("{\"b\":1,\"a\":{\"y\":[1,2],\"x\":\"t\"},\"id\":7}");
		final JsonNode b = Json.parse("{\"a\":{\"x\":\"t\",\"y\":[1,2]},\"b\":1,\"id\":9}");
		check(ConfigPromotion.hash(ConfigPromotion.withoutIds(a)).equals(ConfigPromotion.hash(ConfigPromotion.withoutIds(b))), "same item, other key order and id: same hash");
		check(!ConfigPromotion.hash(a).equals(ConfigPromotion.hash(Json.parse("{\"b\":2,\"a\":{\"y\":[1,2],\"x\":\"t\"},\"id\":7}"))), "another value: another hash");
		check(!ConfigPromotion.hash(Json.parse("{\"y\":[1,2]}")).equals(ConfigPromotion.hash(Json.parse("{\"y\":[2,1]}"))), "list order counts");
		check(ConfigPromotion.hash(a).length() == 64, "SHA-256 in hexadecimal");
		final List<String> ids = Arrays.asList(ConfigPromotion.withoutIds(Json.parse("{\"id\":1,\"children\":[{\"id\":2,\"label\":\"x\"}]}")).toString());
		check(!ids.get(0).contains("\"id\""), "ids removed at every depth: " + ids);

		// a flow is compared as the import would write it: its dataspaces and those of its sub-object mappings changed
		final java.util.Map<String, String> change = new java.util.HashMap<String, String>();
		change.put("Dev", "Prod");
		final JsonNode flow = Json.parse("{\"label\":\"F\",\"dataspace\":\"Dev\",\"children\":[{\"label\":\"C\",\"dataspace\":\"Dev\"}]}");
		final JsonNode moved = ConnectorsPromotion.mapped(flow, change);
		check("Prod".equals(moved.path("dataspace").asText()) && "Prod".equals(moved.path("children").path(0).path("dataspace").asText()), "flow mapped: " + moved);
		check("Dev".equals(flow.path("dataspace").asText()), "the file's data is left as it is");
		check(ConfigPromotion.hash(moved).equals(ConfigPromotion.hash(Json.parse("{\"label\":\"F\",\"dataspace\":\"Prod\",\"children\":[{\"label\":\"C\",\"dataspace\":\"Prod\"}]}"))),
			"mapped flow hashes as the flow written here");

		// the provider registers on the platform MBean server and answers by reflection, as another web application calls it
		final javax.management.MBeanServer server = java.lang.management.ManagementFactory.getPlatformMBeanServer();
		final javax.management.ObjectName name = new javax.management.ObjectName("com.on.ebx.promotion:type=Provider,module=ebx-connectors");
		ConnectorsPromotionProvider.register();
		check(server.isRegistered(name), "registered under its ObjectName");
		check("ebx-connectors".equals(server.getAttribute(name, "Module")) && "1.0.0".equals(server.getAttribute(name, "ContractVersion")), "module and contract read");
		final Object answer = server.invoke(name, "handle", new Object[] { null, "not json" }, new String[] { Object.class.getName(), String.class.getName() });
		check(String.valueOf(answer).contains("\"error\""), "handle answers an error, never throws: " + answer);
		ConnectorsPromotionProvider.unregister();
		check(!server.isRegistered(name), "unregistered");

		System.out.println("PromotionEnvelopeTest: OK");
	}

	private static void check(final boolean pCondition, final String pMessage)
	{
		if (!pCondition)
		{
			throw new AssertionError(pMessage);
		}
	}
}
