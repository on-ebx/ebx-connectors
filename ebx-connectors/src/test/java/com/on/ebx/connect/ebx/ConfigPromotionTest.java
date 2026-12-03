package com.on.ebx.connect.ebx;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.on.ebx.connect.core.Json;

/** What a configuration document names, and the change of dataspaces an import applies before writing. */
public final class ConfigPromotionTest
{
	private ConfigPromotionTest() { }

	private static final String DOC = "{\"format\":\"ebx-connectors-config\",\"version\":1,"
		+ "\"connectors\":[{\"id\":\"GLEIF\"},{\"id\":\"CRM\"}],"
		+ "\"mappings\":["
		+ "{\"label\":\"Companies from GLEIF\",\"connector\":\"GLEIF\",\"dataspace\":\"Companies\",\"children\":["
		+ "  {\"label\":\"Addresses\",\"children\":[{\"label\":\"Lines\",\"connector\":\"OTHER\",\"dataspace\":\"Archive\"}]}]},"
		+ "{\"label\":\"Generic\",\"connector\":\"CRM\",\"dataspace\":null},"
		+ "{\"label\":\"Blank\",\"connector\":\"CRM\",\"dataspace\":\"  \"}"
		+ "]}";

	public static void main(final String[] pArgs) throws Exception
	{
		final JsonNode doc = Json.parse(ConfigPromotionTest.DOC);
		check(ConfigPromotion.connectionIds(doc).equals(Arrays.asList("GLEIF", "CRM")), "connections defined: " + ConfigPromotion.connectionIds(doc));
		check(ConfigPromotion.usedConnections(doc).equals(Arrays.asList("GLEIF", "OTHER", "CRM")),
			"connections used, a sub-object mapping taking its parent's: " + ConfigPromotion.usedConnections(doc));
		check(ConfigPromotion.dataspaces(doc).equals(Arrays.asList("Companies", "Archive", "")),
			"dataspaces, a child inheriting, generic once: " + ConfigPromotion.dataspaces(doc));

		check(ConfigPromotion.remapDataspaces(doc, new LinkedHashMap<String, String>()) == doc, "no change: the same document");
		final Map<String, String> changes = new LinkedHashMap<String, String>();
		changes.put("Companies", " CompaniesProd ");
		changes.put("Archive", "");
		final JsonNode moved = ConfigPromotion.remapDataspaces(doc, changes);
		check("Companies".equals(doc.path("mappings").get(0).path("dataspace").asText()), "the source document is not changed");
		check("CompaniesProd".equals(moved.path("mappings").get(0).path("dataspace").asText()), "root mapping moved, value trimmed");
		final JsonNode lines = moved.path("mappings").get(0).path("children").get(0).path("children").get(0);
		check(lines.path("dataspace").isNull(), "a blank target makes the mapping generic");
		check(!moved.path("mappings").get(0).path("children").get(0).has("dataspace"), "a child without its own dataspace keeps inheriting");
		check(moved.path("mappings").get(1).path("dataspace").isNull(), "a generic mapping stays generic");
		check(ConfigPromotion.dataspaces(moved).equals(Arrays.asList("CompaniesProd", "")), "after the change: " + ConfigPromotion.dataspaces(moved));

		check(ConfigPromotion.connectionIds(null).isEmpty() && ConfigPromotion.usedConnections(Json.parse("{}")).isEmpty(), "empty documents name nothing");
		System.out.println("ConfigPromotionTest OK");
	}

	private static void check(final boolean pCondition, final String pMessage)
	{
		if (!pCondition)
		{
			throw new AssertionError(pMessage);
		}
	}
}
