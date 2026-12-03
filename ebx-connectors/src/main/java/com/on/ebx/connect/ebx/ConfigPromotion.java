package com.on.ebx.connect.ebx;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Pure helpers for moving part of the configuration from one environment to another with a document of
 * {@link ConfigTransfer}: what a document names (connections it defines, connections its mappings use, dataspaces its
 * mappings write to) and the change of dataspaces an import applies before writing. No EBX call here.
 */
public final class ConfigPromotion
{
	private ConfigPromotion()
	{
	}

	/** The ids of the connections the document defines, in document order. */
	public static List<String> connectionIds(final JsonNode pDocument)
	{
		final Set<String> out = new LinkedHashSet<String>();
		final JsonNode connectors = pDocument == null ? null : pDocument.get("connectors");
		if (connectors != null && connectors.isArray())
		{
			for (final JsonNode c : connectors)
			{
				final String id = ConfigPromotion.text(c, "id");
				if (id != null)
				{
					out.add(id);
				}
			}
		}
		return new ArrayList<String>(out);
	}

	/** The ids of the connections the document's mappings use (sub-object mappings included), in document order. */
	public static List<String> usedConnections(final JsonNode pDocument)
	{
		final Set<String> out = new LinkedHashSet<String>();
		final JsonNode mappings = pDocument == null ? null : pDocument.get("mappings");
		if (mappings != null && mappings.isArray())
		{
			for (final JsonNode m : mappings)
			{
				ConfigPromotion.collect(m, null, out, "connector");
			}
		}
		return new ArrayList<String>(out);
	}

	/**
	 * The dataspaces the document's mappings name, in document order; a mapping without one (generic) is listed as "" once.
	 * A sub-object mapping without its own takes its parent's, as the import does.
	 */
	public static List<String> dataspaces(final JsonNode pDocument)
	{
		final Set<String> out = new LinkedHashSet<String>();
		final JsonNode mappings = pDocument == null ? null : pDocument.get("mappings");
		if (mappings != null && mappings.isArray())
		{
			for (final JsonNode m : mappings)
			{
				ConfigPromotion.collectDataspaces(m, "", out);
			}
		}
		return new ArrayList<String>(out);
	}

	/**
	 * A copy of the document whose mappings (sub-object mappings included) name another dataspace: {@code pChanges} maps a dataspace
	 * of the document to the one to write, a blank value removes it (the mapping becomes generic). The document itself is not changed; without changes it is returned as is.
	 */
	public static JsonNode remapDataspaces(final JsonNode pDocument, final Map<String, String> pChanges)
	{
		if (pDocument == null || pChanges == null || pChanges.isEmpty() || !pDocument.isObject())
		{
			return pDocument;
		}
		final ObjectNode copy = ((ObjectNode) pDocument).deepCopy();
		final JsonNode mappings = copy.get("mappings");
		if (mappings != null && mappings.isArray())
		{
			for (final JsonNode m : mappings)
			{
				ConfigPromotion.remap(m, pChanges);
			}
		}
		return copy;
	}

	private static void remap(final JsonNode pMapping, final Map<String, String> pChanges)
	{
		if (!(pMapping instanceof ObjectNode))
		{
			return;
		}
		final ObjectNode m = (ObjectNode) pMapping;
		final String current = ConfigPromotion.text(m, "dataspace");
		if (current != null && pChanges.containsKey(current))
		{
			final String target = pChanges.get(current);
			if (target == null || target.trim().isEmpty())
			{
				m.putNull("dataspace");
			}
			else
			{
				m.put("dataspace", target.trim());
			}
		}
		final JsonNode children = m.get("children");
		if (children != null && children.isArray())
		{
			for (final JsonNode child : children)
			{
				ConfigPromotion.remap(child, pChanges);
			}
		}
	}

	private static void collect(final JsonNode pMapping, final String pInherited, final Set<String> pOut, final String pField)
	{
		if (pMapping == null || !pMapping.isObject())
		{
			return;
		}
		final String own = ConfigPromotion.text(pMapping, pField);
		final String value = own != null ? own : pInherited;
		if (value != null)
		{
			pOut.add(value);
		}
		final JsonNode children = pMapping.get("children");
		if (children != null && children.isArray())
		{
			for (final JsonNode child : children)
			{
				ConfigPromotion.collect(child, value, pOut, pField);
			}
		}
	}

	private static void collectDataspaces(final JsonNode pMapping, final String pInherited, final Set<String> pOut)
	{
		if (pMapping == null || !pMapping.isObject())
		{
			return;
		}
		final String own = ConfigPromotion.text(pMapping, "dataspace");
		final String value = own != null ? own : pInherited;
		pOut.add(value);
		final JsonNode children = pMapping.get("children");
		if (children != null && children.isArray())
		{
			for (final JsonNode child : children)
			{
				ConfigPromotion.collectDataspaces(child, value, pOut);
			}
		}
	}

	/**
	 * A copy of an exported connection or flow without its numbers ({@code id}, at every level): they are auto-increment keys of the
	 * environment that wrote the document, differ everywhere else, and an import never uses them. What stays identifies the item
	 * by its business fields, so that two environments holding the same flow write the same {@link #hash}.
	 */
	public static JsonNode withoutIds(final JsonNode pNode)
	{
		if (pNode == null)
		{
			return null;
		}
		final JsonNode copy = pNode.deepCopy();
		ConfigPromotion.stripIds(copy);
		return copy;
	}

	private static void stripIds(final JsonNode pNode)
	{
		if (pNode instanceof ObjectNode)
		{
			((ObjectNode) pNode).remove("id");
			for (final JsonNode child : pNode)
			{
				ConfigPromotion.stripIds(child);
			}
		}
		else if (pNode != null && pNode.isArray())
		{
			for (final JsonNode child : pNode)
			{
				ConfigPromotion.stripIds(child);
			}
		}
	}

	/** The JSON text with the keys of every object sorted, arrays kept in order: the same value always writes the same text. */
	public static String canonical(final JsonNode pNode)
	{
		final StringBuilder out = new StringBuilder();
		ConfigPromotion.canonical(pNode, out);
		return out.toString();
	}

	private static void canonical(final JsonNode pNode, final StringBuilder pOut)
	{
		if (pNode == null || pNode.isNull() || pNode.isMissingNode())
		{
			pOut.append("null");
		}
		else if (pNode.isObject())
		{
			final java.util.TreeMap<String, JsonNode> sorted = new java.util.TreeMap<String, JsonNode>();
			for (final java.util.Iterator<Map.Entry<String, JsonNode>> it = pNode.fields(); it.hasNext();)
			{
				final Map.Entry<String, JsonNode> e = it.next();
				sorted.put(e.getKey(), e.getValue());
			}
			pOut.append('{');
			boolean first = true;
			for (final Map.Entry<String, JsonNode> e : sorted.entrySet())
			{
				pOut.append(first ? "" : ",").append(com.fasterxml.jackson.databind.node.TextNode.valueOf(e.getKey()).toString()).append(':');
				ConfigPromotion.canonical(e.getValue(), pOut);
				first = false;
			}
			pOut.append('}');
		}
		else if (pNode.isArray())
		{
			pOut.append('[');
			boolean first = true;
			for (final JsonNode child : pNode)
			{
				pOut.append(first ? "" : ",");
				ConfigPromotion.canonical(child, pOut);
				first = false;
			}
			pOut.append(']');
		}
		else
		{
			pOut.append(pNode.toString());
		}
	}

	/** SHA-256, hexadecimal, of {@link #canonical}: the fingerprint of an exported item (contract ebx-promotion.provider 1.0.0). */
	public static String hash(final JsonNode pNode)
	{
		try
		{
			final byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(ConfigPromotion.canonical(pNode).getBytes("UTF-8"));
			final StringBuilder hex = new StringBuilder();
			for (final byte b : digest)
			{
				hex.append(String.format("%02x", Integer.valueOf(b & 0xff)));
			}
			return hex.toString();
		}
		catch (final Exception ex)
		{
			throw new IllegalStateException("SHA-256 is not available", ex);
		}
	}

	/** A trimmed text field, null when absent, null or blank. */
	static String text(final JsonNode pJson, final String pField)
	{
		final JsonNode node = pJson == null ? null : pJson.get(pField);
		if (node == null || node.isNull())
		{
			return null;
		}
		final String text = node.asText().trim();
		return text.isEmpty() ? null : text;
	}
}
