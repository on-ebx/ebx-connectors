package com.on.ebx.connect.ebx.ui;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.on.ebx.connect.core.Json;
import com.on.ebx.connect.ebx.promotion.PromotionEnvelope;

/** What the export picker sends and takes, and when the import screen holds a section as failed. */
public final class ConfigTransferScreensTest
{
	private ConfigTransferScreensTest() { }

	public static void main(final String[] pArgs) throws Exception
	{
		// a reference survives the form, whatever its key holds
		for (final String key : new String[] { "Companies from GLEIF", "urn:ebx:module:x:/WEB-INF/ebx/schemas/X.xsd|/root/T|Ventes é/ü", "a/b/c" })
		{
			final String ref = PromotionEnvelope.ref("ebx-layout-designer", "explorer", key);
			check(ref.equals(ConfigExportUserService.decode(ConfigExportUserService.encode(ref))), "round trip of " + key);
		}
		check(ConfigExportUserService.decode("not a reference") == null, "a value of another form is ignored");
		check(ConfigExportUserService.decode(null) == null, "no value");

		// a ticked connection brings its flows; the whole configuration takes every item of every module
		final Map<String, JsonNode> inventories = new LinkedHashMap<String, JsonNode>();
		inventories.put("ebx-connectors", Json.parse("{\"items\":["
			+ "{\"kind\":\"connection\",\"key\":\"GLEIF\"},{\"kind\":\"connection\",\"key\":\"CRM\"},"
			+ "{\"kind\":\"flow\",\"key\":\"F1\",\"parent\":{\"kind\":\"connection\",\"key\":\"GLEIF\"}},"
			+ "{\"kind\":\"flow\",\"key\":\"F2\",\"parent\":{\"kind\":\"connection\",\"key\":\"GLEIF\"}},"
			+ "{\"kind\":\"flow\",\"key\":\"F3\",\"parent\":{\"kind\":\"connection\",\"key\":\"CRM\"}}]}"));
		inventories.put("ebx-layout-designer", Json.parse("{\"items\":[{\"kind\":\"form\",\"key\":\"M|/root/T\"}]}"));
		final Set<String> chosen = new LinkedHashSet<String>(Arrays.asList(PromotionEnvelope.ref("ebx-connectors", "connection", "GLEIF"),
			PromotionEnvelope.ref("ebx-connectors", "flow", "F3")));
		final Set<String> refs = ConfigExportUserService.expand(chosen, false, inventories);
		check(refs.size() == 4 && refs.contains(PromotionEnvelope.ref("ebx-connectors", "flow", "F2"))
			&& !refs.contains(PromotionEnvelope.ref("ebx-connectors", "connection", "CRM")), "GLEIF with its two flows, and F3 alone: " + refs);
		check(ConfigExportUserService.expand(chosen, true, inventories).size() == 6, "whole configuration: every item");
		check(ConfigExportUserService.expand(new LinkedHashSet<String>(), false, inventories).isEmpty(), "nothing ticked: nothing");

		// a section answer that writes nothing
		check(ConfigImportUserService.failed(Json.parse("{\"error\":{\"type\":\"FORBIDDEN\",\"message\":\"x\"}}")), "the provider refused the call");
		check(ConfigImportUserService.failed(Json.parse("{\"items\":[],\"error\":\"Connection X is missing\"}")), "the check refused the section");
		check(!ConfigImportUserService.failed(Json.parse("{\"items\":[{\"action\":\"refused\"}],\"warnings\":[]}")), "one item refused: the section still runs");
		check(!ConfigImportUserService.failed(Json.parse("{\"items\":[],\"error\":\"\"}")), "an empty error is no error");
		check(ConfigImportUserService.failed(null), "no answer");

		System.out.println("ConfigTransferScreensTest: OK");
	}

	private static void check(final boolean pCondition, final String pMessage)
	{
		if (!pCondition)
		{
			throw new AssertionError(pMessage);
		}
	}
}
