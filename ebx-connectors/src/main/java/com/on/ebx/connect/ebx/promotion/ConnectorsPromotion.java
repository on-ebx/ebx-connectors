package com.on.ebx.connect.ebx.promotion;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.on.ebx.connect.core.Json;
import com.on.ebx.connect.ebx.ConfigPromotion;
import com.on.ebx.connect.ebx.ConfigTransfer;
import com.on.ebx.connect.ebx.ConnectorsAccess;
import com.orchestranetworks.instance.HomeKey;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.service.Session;

/**
 * The operations of the Connectors promotion provider (docs/PROMOTION.md). Items: {@code connection} (key = connector id) and
 * {@code flow} (key = label of the root mapping; a flow carries its sub-object mappings, rules and inputs). A flow depends on its
 * connection. {@code keepExisting} keeps existing connections as they are; flows are always brought to the file's version
 * (an unchanged flow is reported {@code unchanged} and not written). The MANAGE right of Connectors is required.
 */
final class ConnectorsPromotion
{
	static final String KIND_CONNECTION = "connection";
	static final String KIND_FLOW = "flow";

	private final Session session;
	private final Repository repository;
	private final boolean french;

	ConnectorsPromotion(final Session pSession, final Repository pRepository)
	{
		this.session = pSession;
		this.repository = pRepository;
		final Locale locale = pSession.getLocale();
		this.french = locale != null && "fr".equals(locale.getLanguage());
	}

	JsonNode call(final String pMethod, final JsonNode pParams) throws PromotionErrors.Failure
	{
		if ("describe".equals(pMethod))
		{
			return this.describe();
		}
		if (!ConnectorsAccess.has(this.session, ConnectorsAccess.Right.MANAGE))
		{
			throw new PromotionErrors.Failure(PromotionErrors.FORBIDDEN, "moving Connectors configuration needs the MANAGE right of the Connectors module");
		}
		if ("inventory".equals(pMethod))
		{
			return this.inventory();
		}
		if ("export".equals(pMethod))
		{
			return this.export(pParams.path("items"));
		}
		if ("check".equals(pMethod) || "import".equals(pMethod))
		{
			return this.apply(pParams.path("section"), pParams.path("options"), "check".equals(pMethod));
		}
		throw new PromotionErrors.Failure(PromotionErrors.INVALID_REQUEST, "unknown method " + pMethod + " (describe, inventory, export, check, import)");
	}

	private String t(final String pEnglish, final String pFrench)
	{
		return this.french ? pFrench : pEnglish;
	}

	private ObjectNode describe()
	{
		final ObjectNode out = Json.object();
		out.put("module", ConnectorsPromotionProvider.MODULE);
		out.put("label", "Connectors");
		out.put("version", com.on.ebx.connect.core.ModuleVersion.version());
		out.put("contract", ConnectorsPromotionProvider.CONTRACT);
		final ArrayNode kinds = out.putArray("kinds");
		ConnectorsPromotion.kind(kinds, KIND_CONNECTION, this.t("Connection", "Connexion"), this.t("Connections", "Connexions"));
		ConnectorsPromotion.kind(kinds, KIND_FLOW, this.t("Flow", "Flux"), this.t("Flows", "Flux"));
		return out;
	}

	private static void kind(final ArrayNode pKinds, final String pKind, final String pLabel, final String pPlural)
	{
		final ObjectNode k = pKinds.addObject();
		k.put("kind", pKind);
		k.put("label", pLabel);
		k.put("plural", pPlural);
	}

	private ObjectNode inventory()
	{
		final ObjectNode inventory = ConfigTransfer.inventory(this.repository);
		final ObjectNode out = Json.object();
		final ArrayNode items = out.putArray("items");
		final Map<String, String> connectionLabels = new HashMap<String, String>();
		for (final JsonNode c : inventory.path("connectors"))
		{
			final String id = c.path("id").asText();
			connectionLabels.put(id, c.path("label").asText(id));
			final ObjectNode item = items.addObject();
			item.put("kind", KIND_CONNECTION);
			item.put("key", id);
			item.put("label", c.path("label").asText(id));
			item.put("detail", id + " · " + c.path("type").asText(""));
		}
		final Map<String, Integer> labels = ConnectorsPromotion.labelCounts(inventory);
		for (final JsonNode f : inventory.path("flows"))
		{
			final String label = f.path("label").asText("");
			final String connector = f.path("connector").asText("");
			final ObjectNode item = items.addObject();
			item.put("kind", KIND_FLOW);
			item.put("key", label);
			item.put("label", label);
			item.put("group", connector);
			final StringBuilder detail = new StringBuilder(f.path("direction").asText("") + " · " + f.path("operation").asText("") + " · "
				+ f.path("dataset").asText("") + " " + f.path("tablePath").asText(""));
			if (f.path("subFlows").asInt(0) > 0)
			{
				detail.append(" · ").append(this.t(f.path("subFlows").asInt() + " sub-object mapping(s)", f.path("subFlows").asInt() + " mapping(s) de sous-objet"));
			}
			if (labels.get(label).intValue() > 1)
			{
				detail.append(" · ").append(this.t("label used by several flows: rename it before moving it", "libellé porté par plusieurs flux : renommez-le avant de le déplacer"));
			}
			item.put("detail", detail.toString());
			final ObjectNode parent = item.putObject("parent");
			parent.put("kind", KIND_CONNECTION);
			parent.put("key", connector);
			final ObjectNode dep = item.putArray("dependsOn").addObject();
			dep.put("module", ConnectorsPromotionProvider.MODULE);
			dep.put("kind", KIND_CONNECTION);
			dep.put("key", connector);
		}
		return out;
	}

	private static Map<String, Integer> labelCounts(final JsonNode pInventory)
	{
		final Map<String, Integer> out = new HashMap<String, Integer>();
		for (final JsonNode f : pInventory.path("flows"))
		{
			final String label = f.path("label").asText("");
			final Integer n = out.get(label);
			out.put(label, Integer.valueOf(n == null ? 1 : n.intValue() + 1));
		}
		return out;
	}

	/** Label of a root mapping → its ids (several when the label is shared), from the inventory. */
	private Map<String, List<String>> flowIdsByLabel()
	{
		final Map<String, List<String>> out = new LinkedHashMap<String, List<String>>();
		for (final JsonNode f : ConfigTransfer.inventory(this.repository).path("flows"))
		{
			final String label = f.path("label").asText("");
			if (!out.containsKey(label))
			{
				out.put(label, new ArrayList<String>());
			}
			out.get(label).add(f.path("id").asText());
		}
		return out;
	}

	private ObjectNode export(final JsonNode pItems) throws PromotionErrors.Failure
	{
		final Map<String, List<String>> byLabel = this.flowIdsByLabel();
		final ObjectNode out = Json.object();
		final ObjectNode section = out.putObject("section");
		section.put("module", ConnectorsPromotionProvider.MODULE);
		section.put("version", com.on.ebx.connect.core.ModuleVersion.version());
		section.put("contract", ConnectorsPromotionProvider.CONTRACT);
		final ArrayNode items = section.putArray("items");
		final ArrayNode missing = out.putArray("missing");
		final ArrayNode secrets = out.putArray("secrets");
		final Set<String> done = new LinkedHashSet<String>();
		for (final JsonNode wanted : pItems)
		{
			final String kind = wanted.path("kind").asText("");
			final String key = wanted.path("key").asText("");
			if (!done.add(kind + "\u0000" + key))
			{
				continue;
			}
			if (KIND_CONNECTION.equals(kind))
			{
				final JsonNode doc = ConfigTransfer.export(this.repository, key, false).path("connectors");
				if (doc.size() == 0)
				{
					missing.add(kind + " " + key);
					continue;
				}
				final JsonNode data = doc.get(0);
				final ObjectNode item = ConnectorsPromotion.item(items, kind, key, data.path("label").asText(key), data);
				final List<String> names = new ArrayList<String>();
				if (data.path("secrets").path("password").asBoolean(false))
				{
					names.add("password");
				}
				if (data.path("secrets").path("apiKey").asBoolean(false))
				{
					names.add("apiKey");
				}
				for (final JsonNode p : data.path("secrets").path("properties"))
				{
					names.add(p.asText());
				}
				if (!names.isEmpty())
				{
					final ObjectNode s = secrets.addObject();
					s.put("kind", kind);
					s.put("key", key);
					s.put("label", item.path("label").asText());
					final ArrayNode n = s.putArray("names");
					for (final String name : names)
					{
						n.add(name);
					}
				}
			}
			else if (KIND_FLOW.equals(kind))
			{
				final List<String> ids = byLabel.get(key);
				if (ids == null || ids.isEmpty())
				{
					missing.add(kind + " " + key);
					continue;
				}
				if (ids.size() > 1)
				{
					throw new PromotionErrors.Failure(PromotionErrors.INVALID_REQUEST, "several flows are labelled \"" + key
						+ "\": give each a label of its own before moving it (the label identifies a flow in every environment)");
				}
				final JsonNode data = ConfigPromotion.withoutIds(ConfigTransfer.exportMapping(this.repository, ids.get(0)));
				final ObjectNode item = ConnectorsPromotion.item(items, kind, key, key, data);
				final ObjectNode dep = item.putArray("dependsOn").addObject();
				dep.put("module", ConnectorsPromotionProvider.MODULE);
				dep.put("kind", KIND_CONNECTION);
				dep.put("key", data.path("connector").asText(""));
			}
			else
			{
				missing.add(kind + " " + key);
			}
		}
		return out;
	}

	private static ObjectNode item(final ArrayNode pItems, final String pKind, final String pKey, final String pLabel, final JsonNode pData)
	{
		final ObjectNode item = pItems.addObject();
		item.put("kind", pKind);
		item.put("key", pKey);
		item.put("label", pLabel);
		item.put("hash", ConfigPromotion.hash(pData));
		item.set("data", pData);
		return item;
	}

	/** The section as a {@link ConfigTransfer} document, unchanged items left out; a document of ConfigTransfer itself is read as is. */
	private ObjectNode apply(final JsonNode pSection, final JsonNode pOptions, final boolean pCheck)
	{
		final ConfigTransfer.Options options = new ConfigTransfer.Options();
		options.keepExistingConnections = pOptions.path("keepExisting").asBoolean(true);
		for (final java.util.Iterator<Map.Entry<String, JsonNode>> it = pOptions.path("dataspaces").fields(); it.hasNext();)
		{
			final Map.Entry<String, JsonNode> e = it.next();
			options.dataspaces.put(e.getKey(), e.getValue().isNull() ? "" : e.getValue().asText(""));
		}
		final ObjectNode out = Json.object();
		final ArrayNode items = out.putArray("items");
		final ArrayNode warnings = out.putArray("warnings");
		final ArrayNode secretsToEnter = out.putArray("secretsToEnter");
		final ArrayNode dataspaces = out.putArray("dataspaces");

		final ObjectNode document = Json.object();
		document.put("format", "ebx-connectors-config");
		document.put("version", 1);
		final ArrayNode connectors = document.putArray("connectors");
		final ArrayNode mappings = document.putArray("mappings");
		final List<ObjectNode> unchanged = new ArrayList<ObjectNode>();
		// every flow of the section, unchanged ones included: the dataspaces the section names
		final ObjectNode everyFlow = Json.object();
		if ("ebx-connectors-config".equals(pSection.path("format").asText()))
		{
			// a file written by the Connectors-only export: every item is taken, none is compared
			for (final JsonNode c : pSection.path("connectors"))
			{
				connectors.add(c);
			}
			for (final JsonNode m : pSection.path("mappings"))
			{
				mappings.add(m);
			}
			everyFlow.set("mappings", mappings);
		}
		else
		{
			final Map<String, List<String>> byLabel = this.flowIdsByLabel();
			final ArrayNode everyMapping = everyFlow.putArray("mappings");
			for (final JsonNode item : pSection.path("items"))
			{
				final String kind = item.path("kind").asText("");
				final String key = item.path("key").asText("");
				// the data is compared, not the hash written next to it: a file edited by hand is taken as edited
				final String incoming = ConfigPromotion.hash(item.path("data"));
				if (!incoming.equals(item.path("hash").asText()))
				{
					warnings.add(kind + " " + key + ": changed after the export (its data no longer matches its fingerprint); the data of the file is used");
				}
				if (KIND_FLOW.equals(kind))
				{
					everyMapping.add(item.path("data"));
				}
				// compared as it would be written here: with the dataspaces changed as the options ask
				final String comparable = KIND_FLOW.equals(kind) && !options.dataspaces.isEmpty()
					? ConfigPromotion.hash(ConnectorsPromotion.mapped(item.path("data"), options.dataspaces)) : incoming;
				final String current = this.currentHash(kind, key, byLabel);
				if (current != null && current.equals(comparable))
				{
					final ObjectNode same = Json.object();
					same.put("kind", kind);
					same.put("key", key);
					same.put("label", item.path("label").asText(key));
					same.put("action", "unchanged");
					unchanged.add(same);
					continue;
				}
				if (KIND_CONNECTION.equals(kind))
				{
					connectors.add(item.path("data"));
				}
				else if (KIND_FLOW.equals(kind))
				{
					mappings.add(item.path("data"));
				}
				else
				{
					warnings.add("unknown kind " + kind + " (" + key + "): left out");
				}
			}
		}
		// the dataspaces the flows name, as written in the file, and whether each exists here
		for (final String ds : ConfigPromotion.dataspaces(everyFlow))
		{
			final ObjectNode d = dataspaces.addObject();
			d.put("name", ds);
			d.put("exists", ds.isEmpty() || this.exists(ds));
		}
		if (connectors.size() > 0 || mappings.size() > 0)
		{
			final ObjectNode report = ConfigTransfer.importConfig(this.session, this.repository, document, pCheck, options);
			if (report.has("error"))
			{
				out.put("error", report.path("error").asText());
			}
			for (final JsonNode i : report.path("items"))
			{
				final String kind = i.path("kind").asText();
				if (!"connection".equals(kind) && !"flow".equals(kind))
				{
					continue; // sub-object mappings go with their flow
				}
				final ObjectNode item = items.addObject();
				item.put("kind", "connection".equals(kind) ? KIND_CONNECTION : KIND_FLOW);
				item.put("key", i.path("key").asText());
				item.put("label", i.path("label").asText(i.path("key").asText()));
				item.put("action", i.path("action").asText());
				if ("flow".equals(kind))
				{
					item.put("note", i.path("direction").asText("") + " · " + i.path("dataset").asText("") + " " + i.path("tablePath").asText("")
						+ (i.path("dataspace").isNull() || i.path("dataspace").asText("").isEmpty() ? "" : " · " + i.path("dataspace").asText()));
				}
			}
			for (final JsonNode w : report.path("warnings"))
			{
				warnings.add(w);
			}
			for (final JsonNode s : report.path("secretsToEnter"))
			{
				secretsToEnter.add(KIND_CONNECTION + " " + s.asText());
			}
		}
		for (final ObjectNode same : unchanged)
		{
			items.add(same);
		}
		return out;
	}

	/** The hash of an item as it is here (null when there is no such item, or no single one). */
	/** A flow as the import would write it: its dataspaces (and those of its sub-object mappings) changed as asked. */
	static JsonNode mapped(final JsonNode pFlow, final Map<String, String> pDataspaces)
	{
		final ObjectNode document = Json.object();
		document.putArray("mappings").add(pFlow);
		return ConfigPromotion.remapDataspaces(document, pDataspaces).path("mappings").path(0);
	}

	private String currentHash(final String pKind, final String pKey, final Map<String, List<String>> pByLabel)
	{
		if (KIND_CONNECTION.equals(pKind))
		{
			final JsonNode doc = ConfigTransfer.export(this.repository, pKey, false).path("connectors");
			return doc.size() == 0 ? null : ConfigPromotion.hash(doc.get(0));
		}
		if (KIND_FLOW.equals(pKind))
		{
			final List<String> ids = pByLabel.get(pKey);
			return ids == null || ids.size() != 1 ? null : ConfigPromotion.hash(ConfigPromotion.withoutIds(ConfigTransfer.exportMapping(this.repository, ids.get(0))));
		}
		return null;
	}

	private boolean exists(final String pDataspace)
	{
		try
		{
			return this.repository.lookupHome(HomeKey.forBranchName(pDataspace)) != null;
		}
		catch (final Exception ex)
		{
			return false;
		}
	}
}
