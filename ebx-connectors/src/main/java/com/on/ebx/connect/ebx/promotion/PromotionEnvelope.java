package com.on.ebx.connect.ebx.promotion;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.on.ebx.connect.core.Json;

/** The promotion file and what the screens decide from it, without EBX (docs/PROMOTION.md §4). */
public final class PromotionEnvelope
{
	public static final String FORMAT = "ebx-promotion";
	/** Sections are imported in this order, so that what an item depends on exists first; other modules follow, by name. */
	static final List<String> ORDER = Arrays.asList("ebx-connectors", "ebx-data-catalog", "ebx-layout-designer");

	private PromotionEnvelope()
	{
	}

	/** The modules in import order. */
	public static List<String> order(final Collection<String> pModules)
	{
		final List<String> out = new ArrayList<String>();
		for (final String module : ORDER)
		{
			if (pModules.contains(module))
			{
				out.add(module);
			}
		}
		for (final String module : new TreeSet<String>(pModules))
		{
			if (!out.contains(module))
			{
				out.add(module);
			}
		}
		return out;
	}

	/** A new file with the given sections (module → section), in import order. */
	public static ObjectNode build(final Map<String, JsonNode> pSections, final String pExportedAt)
	{
		final ObjectNode out = Json.object();
		out.put("format", FORMAT);
		out.put("version", 1);
		out.put("exportedAt", pExportedAt);
		final ArrayNode sections = out.putArray("sections");
		for (final String module : PromotionEnvelope.order(pSections.keySet()))
		{
			sections.add(pSections.get(module));
		}
		return out;
	}

	/**
	 * The sections of a file, module → section, in import order; a document of the Connectors-only export
	 * ({@code "format": "ebx-connectors-config"}) is the Connectors section. Null when the file is neither.
	 */
	public static Map<String, JsonNode> sections(final JsonNode pFile)
	{
		if (pFile == null || !pFile.isObject())
		{
			return null;
		}
		final Map<String, JsonNode> found = new LinkedHashMap<String, JsonNode>();
		if ("ebx-connectors-config".equals(pFile.path("format").asText()))
		{
			found.put("ebx-connectors", pFile);
			return found;
		}
		if (!FORMAT.equals(pFile.path("format").asText()))
		{
			return null;
		}
		for (final JsonNode section : pFile.path("sections"))
		{
			final String module = section.path("module").asText("");
			if (!module.isEmpty())
			{
				found.put(module, section);
			}
		}
		final Map<String, JsonNode> ordered = new LinkedHashMap<String, JsonNode>();
		for (final String module : PromotionEnvelope.order(found.keySet()))
		{
			ordered.put(module, found.get(module));
		}
		return ordered;
	}

	/** An item reference, {@code module kind key}. */
	public static String ref(final String pModule, final String pKind, final String pKey)
	{
		return pModule + "\u0000" + pKind + "\u0000" + pKey;
	}

	/**
	 * The chosen items plus everything they depend on, transitively, across modules ({@code dependsOn} of the inventories:
	 * module → inventory result). A dependency that no inventory lists is returned in {@code pUnknown}. Order: chosen first, then
	 * dependencies as found.
	 */
	public static Set<String> withDependencies(final Collection<String> pChosen, final Map<String, JsonNode> pInventories, final Set<String> pUnknown)
	{
		final Map<String, JsonNode> byRef = new LinkedHashMap<String, JsonNode>();
		for (final Map.Entry<String, JsonNode> e : pInventories.entrySet())
		{
			for (final JsonNode item : e.getValue().path("items"))
			{
				byRef.put(PromotionEnvelope.ref(e.getKey(), item.path("kind").asText(), item.path("key").asText()), item);
			}
		}
		final Set<String> out = new LinkedHashSet<String>(pChosen);
		final List<String> todo = new ArrayList<String>(pChosen);
		while (!todo.isEmpty())
		{
			final JsonNode item = byRef.get(todo.remove(0));
			if (item == null)
			{
				continue;
			}
			for (final JsonNode dep : item.path("dependsOn"))
			{
				final String ref = PromotionEnvelope.ref(dep.path("module").asText(), dep.path("kind").asText(), dep.path("key").asText());
				if (!byRef.containsKey(ref))
				{
					if (pUnknown != null)
					{
						pUnknown.add(dep.path("module").asText() + " " + dep.path("kind").asText() + " " + dep.path("key").asText());
					}
					continue;
				}
				if (out.add(ref))
				{
					todo.add(ref);
				}
			}
		}
		return out;
	}

	/** Module → the items to ask that module's export for, from item references. */
	public static Map<String, ArrayNode> byModule(final Collection<String> pRefs)
	{
		final Map<String, ArrayNode> out = new LinkedHashMap<String, ArrayNode>();
		for (final String ref : pRefs)
		{
			final String[] parts = ref.split("\u0000", 3);
			if (parts.length != 3)
			{
				continue;
			}
			if (!out.containsKey(parts[0]))
			{
				out.put(parts[0], Json.object().putArray("items"));
			}
			final ObjectNode item = out.get(parts[0]).addObject();
			item.put("kind", parts[1]);
			item.put("key", parts[2]);
		}
		return out;
	}
}
