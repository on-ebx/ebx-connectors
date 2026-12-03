package com.on.ebx.connect.ebx.ui;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.management.ObjectName;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.on.ebx.connect.core.ConnectorsPaths;
import com.on.ebx.connect.core.Json;
import com.on.ebx.connect.ebx.ConfigTransfer;
import com.on.ebx.connect.ebx.promotion.PromotionEnvelope;
import com.on.ebx.connect.ebx.promotion.PromotionHub;
import com.onwbp.adaptation.Adaptation;
import com.onwbp.adaptation.AdaptationTable;
import com.onwbp.adaptation.RequestResult;
import com.orchestranetworks.service.Session;
import com.orchestranetworks.ui.UIButtonSpecNavigation;
import com.orchestranetworks.ui.UIButtonSpecSubmit;
import com.orchestranetworks.ui.selection.EntitySelection;
import com.orchestranetworks.ui.selection.RecordEntitySelection;
import com.orchestranetworks.ui.selection.TableViewEntitySelection;
import com.orchestranetworks.userservice.UserService;
import com.orchestranetworks.userservice.UserServiceDisplayConfigurator;
import com.orchestranetworks.userservice.UserServiceEvent;
import com.orchestranetworks.userservice.UserServiceEventContext;
import com.orchestranetworks.userservice.UserServiceEventOutcome;
import com.orchestranetworks.userservice.UserServiceObjectContextBuilder;
import com.orchestranetworks.userservice.UserServicePane;
import com.orchestranetworks.userservice.UserServicePaneContext;
import com.orchestranetworks.userservice.UserServicePaneWriter;
import com.orchestranetworks.userservice.UserServiceProcessEventOutcomeContext;
import com.orchestranetworks.userservice.UserServiceSetupDisplayContext;
import com.orchestranetworks.userservice.UserServiceSetupObjectContext;
import com.orchestranetworks.userservice.UserServiceValidateContext;

/**
 * "Export for another environment": the configuration of every accelerator module that offers it (contract
 * {@code ebx-promotion.provider}, docs/PROMOTION.md) is listed by module, with a filter; the person ticks items (a ticked item
 * brings the items listed under it, e.g. a connection its flows), or the whole configuration, then prepares one file with a
 * section per module. What the chosen items depend on, in any module, can come with them. Rows selected in the Connector or
 * Mapping table come ticked. Nothing is written; secrets never leave.
 */
public final class ConfigExportUserService<S extends EntitySelection> implements UserService<S>
{
	private static final int PREVIEW_CHARS = 200_000;

	private final Set<String> chosen = new LinkedHashSet<String>();
	private boolean whole;
	private boolean withDependencies = true;
	/** module → describe / inventory, read at each display */
	private final Map<String, JsonNode> describes = new LinkedHashMap<String, JsonNode>();
	private final Map<String, JsonNode> inventories = new LinkedHashMap<String, JsonNode>();
	private final Map<String, String> unavailable = new LinkedHashMap<String, String>();
	private ObjectNode file;
	/** module → what its export answered: section, missing, secrets, or error */
	private final Map<String, JsonNode> answers = new LinkedHashMap<String, JsonNode>();
	private final List<String> notFound = new ArrayList<String>();
	private String error;
	private boolean prefilled;

	@Override
	public void setupObjectContext(final UserServiceSetupObjectContext<S> pContext, final UserServiceObjectContextBuilder pBuilder)
	{
		if (!pContext.isInitialDisplay())
		{
			return;
		}
		final EntitySelection selection = pContext.getEntitySelection();
		final List<Adaptation> rows = new ArrayList<Adaptation>();
		AdaptationTable table = null;
		if (selection instanceof RecordEntitySelection && ((RecordEntitySelection) selection).getRecord() != null)
		{
			rows.add(((RecordEntitySelection) selection).getRecord());
			table = rows.get(0).getContainerTable();
		}
		else if (selection instanceof TableViewEntitySelection)
		{
			final TableViewEntitySelection view = (TableViewEntitySelection) selection;
			table = view.getTable();
			if (view.getSelectedRecords() != null)
			{
				final RequestResult result = view.getSelectedRecords().execute();
				try
				{
					for (Adaptation row = result.nextAdaptation(); row != null; row = result.nextAdaptation())
					{
						rows.add(row);
					}
				}
				finally
				{
					result.close();
				}
			}
		}
		if (rows.isEmpty())
		{
			return;
		}
		final boolean onConnectors = table != null && ConnectorsPaths.CONNECTOR.equals(table.getTablePath());
		final Map<String, String> labelOf = new LinkedHashMap<String, String>();
		if (!onConnectors)
		{
			for (final JsonNode f : ConfigTransfer.inventory(pContext.getRepository()).path("flows"))
			{
				labelOf.put(f.path("id").asText(), f.path("label").asText(""));
			}
		}
		for (final Adaptation row : rows)
		{
			if (onConnectors)
			{
				this.chosen.add(PromotionEnvelope.ref("ebx-connectors", "connection", row.getString(ConnectorsPaths.Connector.ID)));
			}
			else
			{
				final String root = ConfigTransfer.rootMappingId(pContext.getRepository(), row.getOccurrencePrimaryKey().format());
				if (root != null && labelOf.containsKey(root))
				{
					this.chosen.add(PromotionEnvelope.ref("ebx-connectors", "flow", labelOf.get(root)));
				}
			}
		}
		this.prefilled = !this.chosen.isEmpty();
	}

	@Override
	public void setupDisplay(final UserServiceSetupDisplayContext<S> pContext, final UserServiceDisplayConfigurator pConfigurator)
	{
		final Locale locale = pContext.getSession().getLocale();
		this.read(pContext.getSession());
		if (this.prefilled && this.file == null && this.error == null)
		{
			// opened on selected rows: the file of those rows is ready at once
			this.prefilled = false;
			this.build(pContext.getSession(), locale);
		}
		pConfigurator.setTitle(Messages.get(ConfigExportUserService.class, locale, "configExport.title"));
		final UIButtonSpecSubmit prepare = pConfigurator.newSubmitButton(Messages.get(ConfigExportUserService.class, locale, "configExport.prepare"), new UserServiceEvent()
		{
			@Override
			public UserServiceEventOutcome processEvent(final UserServiceEventContext pEventContext)
			{
				ConfigExportUserService.this.readChoice(pEventContext);
				ConfigExportUserService.this.build(pEventContext.getSession(), pEventContext.getSession().getLocale());
				return null;
			}
		});
		prepare.setId("ftcePrepare");
		final UIButtonSpecNavigation close = pConfigurator.newCloseButton();
		close.setAskBeforeLeavingModifiedForm(false);
		pConfigurator.setLeftButtons(prepare);
		pConfigurator.setRightButtons(close);
		pConfigurator.setContent(new UserServicePane()
		{
			@Override
			public void writePane(final UserServicePaneContext pPaneContext, final UserServicePaneWriter pWriter)
			{
				ThemeTokens.write(pWriter, pPaneContext);
				ConfigExportUserService.this.write(pWriter, pPaneContext.getSession().getLocale());
			}
		});
	}

	/** What each module offers, with the person's rights. */
	private void read(final Session pSession)
	{
		this.describes.clear();
		this.inventories.clear();
		this.unavailable.clear();
		final PromotionHub hub = new PromotionHub(pSession);
		for (final Map.Entry<String, ObjectName> e : hub.providers().entrySet())
		{
			final JsonNode describe = hub.call(e.getValue(), "describe", null);
			final JsonNode inventory = PromotionHub.isError(describe) ? describe : hub.call(e.getValue(), "inventory", null);
			if (PromotionHub.isError(inventory))
			{
				this.unavailable.put(e.getKey(), PromotionHub.errorMessage(inventory));
				continue;
			}
			this.describes.put(e.getKey(), describe);
			this.inventories.put(e.getKey(), inventory);
		}
	}

	private void readChoice(final UserServiceEventContext pContext)
	{
		this.whole = "on".equals(pContext.getParameter("ftceWhole"));
		this.withDependencies = "on".equals(pContext.getParameter("ftceWithDeps"));
		this.chosen.clear();
		final String[] values = pContext.getParameterValues("ftceItem");
		if (values != null)
		{
			for (final String value : values)
			{
				final String ref = ConfigExportUserService.decode(value);
				if (ref != null)
				{
					this.chosen.add(ref);
				}
			}
		}
	}

	/** The references to export: the ticked items and the items listed under a ticked one, or every item of every module. */
	static Set<String> expand(final Set<String> pChosen, final boolean pWhole, final Map<String, JsonNode> pInventories)
	{
		final Set<String> refs = new LinkedHashSet<String>();
		if (!pWhole)
		{
			refs.addAll(pChosen);
		}
		for (final Map.Entry<String, JsonNode> e : pInventories.entrySet())
		{
			for (final JsonNode item : e.getValue().path("items"))
			{
				final String ref = PromotionEnvelope.ref(e.getKey(), item.path("kind").asText(), item.path("key").asText());
				final JsonNode parent = item.path("parent");
				if (pWhole || parent.isObject() && pChosen.contains(PromotionEnvelope.ref(e.getKey(), parent.path("kind").asText(), parent.path("key").asText())))
				{
					refs.add(ref);
				}
			}
		}
		return refs;
	}

	private void build(final Session pSession, final Locale pLocale)
	{
		this.error = null;
		this.file = null;
		this.answers.clear();
		this.notFound.clear();
		final Set<String> refs = ConfigExportUserService.expand(this.chosen, this.whole, this.inventories);
		if (refs.isEmpty())
		{
			this.error = Messages.get(ConfigExportUserService.class, pLocale, "configExport.nothingChosen");
			return;
		}
		final Set<String> unknown = new LinkedHashSet<String>();
		final Set<String> all = this.withDependencies && !this.whole ? PromotionEnvelope.withDependencies(refs, this.inventories, unknown) : refs;
		this.notFound.addAll(unknown);
		final PromotionHub hub = new PromotionHub(pSession);
		final Map<String, ObjectName> providers = hub.providers();
		final Map<String, JsonNode> sections = new LinkedHashMap<String, JsonNode>();
		final Map<String, ArrayNode> byModule = PromotionEnvelope.byModule(all);
		for (final String module : PromotionEnvelope.order(byModule.keySet()))
		{
			final ObjectName provider = providers.get(module);
			if (provider == null)
			{
				this.notFound.add(module);
				continue;
			}
			final ObjectNode params = Json.object();
			params.set("items", byModule.get(module));
			final JsonNode answer = hub.call(provider, "export", params);
			this.answers.put(module, answer);
			if (!PromotionHub.isError(answer))
			{
				sections.put(module, answer.path("section"));
			}
		}
		if (sections.isEmpty())
		{
			this.error = Messages.get(ConfigExportUserService.class, pLocale, "configExport.nothingExported");
			return;
		}
		this.file = PromotionEnvelope.build(sections, new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss").format(new Date()));
	}

	private String fileName()
	{
		final String scope = this.file.path("sections").size() == 1 ? this.file.path("sections").path(0).path("module").asText("configuration").replace("ebx-", "")
			: "configuration";
		return scope + "-" + new SimpleDateFormat("yyyyMMdd-HHmm").format(new Date()) + ".json";
	}

	/** A reference as a form value: its three parts URL-encoded, joined by slashes. */
	static String encode(final String pRef)
	{
		try
		{
			final String[] parts = pRef.split("\u0000", 3);
			return URLEncoder.encode(parts[0], "UTF-8") + "/" + URLEncoder.encode(parts[1], "UTF-8") + "/" + URLEncoder.encode(parts[2], "UTF-8");
		}
		catch (final Exception ex)
		{
			return "";
		}
	}

	static String decode(final String pValue)
	{
		try
		{
			final String[] parts = pValue == null ? new String[0] : pValue.split("/", 3);
			return parts.length != 3 ? null
				: PromotionEnvelope.ref(URLDecoder.decode(parts[0], "UTF-8"), URLDecoder.decode(parts[1], "UTF-8"), URLDecoder.decode(parts[2], "UTF-8"));
		}
		catch (final Exception ex)
		{
			return null;
		}
	}

	private static String t(final Locale pLocale, final String pKey, final Object... pArgs)
	{
		return MappingForm.escape(Messages.get(ConfigExportUserService.class, pLocale, pKey, pArgs));
	}

	private String moduleLabel(final String pModule)
	{
		final JsonNode d = this.describes.get(pModule);
		return d == null ? pModule : d.path("label").asText(pModule);
	}

	private String kindLabel(final String pModule, final String pKind, final boolean pPlural)
	{
		final JsonNode d = this.describes.get(pModule);
		if (d != null)
		{
			for (final JsonNode k : d.path("kinds"))
			{
				if (pKind.equals(k.path("kind").asText()))
				{
					return k.path(pPlural ? "plural" : "label").asText(pKind);
				}
			}
		}
		return pKind;
	}

	private void write(final UserServicePaneWriter pWriter, final Locale pLocale)
	{
		pWriter.add(ConfigTransferStyles.CSS).add("<div class=\"ftct\">");
		pWriter.add("<p class=\"hint\">").add(t(pLocale, "configExport.hint")).add("</p>");
		if (this.error != null)
		{
			pWriter.add("<div class=\"msg err\">").add(MappingForm.escape(this.error)).add("</div>");
		}
		if (this.file != null)
		{
			final String text = ConfigTransferStyles.pretty(this.file);
			this.writeSummary(pWriter, pLocale, text);
			pWriter.add("<details><summary>").add(t(pLocale, "configExport.preview", Integer.valueOf(text.length()))).add("</summary><pre>")
				.add(MappingForm.escape(text.length() > PREVIEW_CHARS ? text.substring(0, PREVIEW_CHARS) + "\n…" : text)).add("</pre></details>");
		}
		this.writePicker(pWriter, pLocale);
		pWriter.add("</div>");
		pWriter.add("<script>").add(ConfigExportUserService.script(pLocale)).add("</script>");
	}

	private void writePicker(final UserServicePaneWriter pWriter, final Locale pLocale)
	{
		pWriter.add("<fieldset class=\"pick\"><legend>").add(t(pLocale, "configExport.scope")).add("</legend>");
		pWriter.add("<div class=\"hint\">").add(t(pLocale, "configExport.pickHint")).add("</div>");
		for (final Map.Entry<String, String> e : this.unavailable.entrySet())
		{
			pWriter.add("<div class=\"msg warn\">").add(t(pLocale, "configExport.moduleUnavailable", e.getKey(), e.getValue())).add("</div>");
		}
		pWriter.add("<label class=\"opt\"><input type=\"checkbox\" name=\"ftceWhole\" id=\"ftceWhole\"").add(this.whole ? " checked" : "").add("/> <b>")
			.add(t(pLocale, "configExport.scope.whole")).add("</b></label>");
		pWriter.add("<div class=\"pickbar\"><input type=\"text\" id=\"ftceFilter\" autocomplete=\"off\" placeholder=\"").add(t(pLocale, "configExport.filter"))
			.add("\"/> <span class=\"sub\" id=\"ftceChosen\"></span> <a href=\"#\" id=\"ftceClear\">").add(t(pLocale, "configExport.clear")).add("</a></div>");
		pWriter.add("<div class=\"picklist\" id=\"ftcePick\">");
		for (final Map.Entry<String, JsonNode> e : this.inventories.entrySet())
		{
			this.writeModule(pWriter, pLocale, e.getKey(), e.getValue().path("items"));
		}
		if (this.inventories.isEmpty())
		{
			pWriter.add("<div class=\"hint\">").add(t(pLocale, "configExport.noProvider")).add("</div>");
		}
		pWriter.add("</div>");
		pWriter.add("<label class=\"opt\"><input type=\"checkbox\" name=\"ftceWithDeps\"").add(this.withDependencies ? " checked" : "").add("/> ")
			.add(t(pLocale, "configExport.withDependencies")).add("</label>");
		pWriter.add("<div class=\"hint\">").add(t(pLocale, "configExport.prepareHint")).add("</div></fieldset>");
	}

	/** One module: items with items under them (a connection and its flows) as expandable rows, the others by group. */
	private void writeModule(final UserServicePaneWriter pWriter, final Locale pLocale, final String pModule, final JsonNode pItems)
	{
		final Set<String> known = new LinkedHashSet<String>();
		for (final JsonNode item : pItems)
		{
			known.add(PromotionEnvelope.ref(pModule, item.path("kind").asText(), item.path("key").asText()));
		}
		final Map<String, List<JsonNode>> children = new LinkedHashMap<String, List<JsonNode>>();
		final List<JsonNode> top = new ArrayList<JsonNode>();
		for (final JsonNode item : pItems)
		{
			final JsonNode parent = item.path("parent");
			final String parentRef = parent.isObject() ? PromotionEnvelope.ref(pModule, parent.path("kind").asText(), parent.path("key").asText()) : null;
			if (parentRef != null && known.contains(parentRef))
			{
				if (!children.containsKey(parentRef))
				{
					children.put(parentRef, new ArrayList<JsonNode>());
				}
				children.get(parentRef).add(item);
			}
			else
			{
				top.add(item);
			}
		}
		final List<JsonNode> withChildren = new ArrayList<JsonNode>();
		final Map<String, List<JsonNode>> byGroup = new LinkedHashMap<String, List<JsonNode>>();
		for (final JsonNode item : top)
		{
			if (children.containsKey(PromotionEnvelope.ref(pModule, item.path("kind").asText(), item.path("key").asText())))
			{
				withChildren.add(item);
				continue;
			}
			final String group = item.path("group").asText(this.kindLabel(pModule, item.path("kind").asText(), true));
			if (!byGroup.containsKey(group))
			{
				byGroup.put(group, new ArrayList<JsonNode>());
			}
			byGroup.get(group).add(item);
		}
		boolean open = this.inventories.size() == 1;
		for (final JsonNode item : pItems)
		{
			open |= this.chosen.contains(PromotionEnvelope.ref(pModule, item.path("kind").asText(), item.path("key").asText()));
		}
		pWriter.add("<details class=\"pm\"").add(open ? " open" : "").add("><summary><b>").add(MappingForm.escape(this.moduleLabel(pModule)))
			.add("</b> <span class=\"sub\">").add(t(pLocale, "configExport.itemCount", Integer.valueOf(pItems.size()))).add("</span></summary>");
		for (final JsonNode item : withChildren)
		{
			this.writeParent(pWriter, pLocale, pModule, item, children.get(PromotionEnvelope.ref(pModule, item.path("kind").asText(), item.path("key").asText())));
		}
		// beside items with children (connections with flows), the other top-level items are folded: they are rarely wanted
		final boolean fold = !withChildren.isEmpty();
		for (final Map.Entry<String, List<JsonNode>> g : byGroup.entrySet())
		{
			boolean groupOpen = !fold;
			for (final JsonNode item : g.getValue())
			{
				groupOpen |= this.chosen.contains(PromotionEnvelope.ref(pModule, item.path("kind").asText(), item.path("key").asText()));
			}
			pWriter.add("<details class=\"pg").add(fold ? " nofl" : "").add("\"").add(groupOpen ? " open" : "").add("><summary>")
				.add(fold ? t(pLocale, "configExport.withoutChildren", g.getKey(), Integer.valueOf(g.getValue().size()))
					: MappingForm.escape(g.getKey()) + " <span class=\"sub\">(" + g.getValue().size() + ")</span>")
				.add("</summary><ul>");
			for (final JsonNode item : g.getValue())
			{
				this.writeLeaf(pWriter, pModule, item, false);
			}
			pWriter.add("</ul></details>");
		}
		pWriter.add("</details>");
	}

	private void writeParent(final UserServicePaneWriter pWriter, final Locale pLocale, final String pModule, final JsonNode pItem, final List<JsonNode> pChildren)
	{
		final String ref = PromotionEnvelope.ref(pModule, pItem.path("kind").asText(), pItem.path("key").asText());
		boolean open = false;
		for (final JsonNode c : pChildren)
		{
			open |= this.chosen.contains(PromotionEnvelope.ref(pModule, c.path("kind").asText(), c.path("key").asText()));
		}
		final String childKinds = this.kindLabel(pModule, pChildren.get(0).path("kind").asText(), true).toLowerCase(pLocale);
		pWriter.add("<div class=\"pc\" data-text=\"").add(MappingForm.escape(ConfigExportUserService.searchText(pItem))).add("\">");
		pWriter.add("<input type=\"checkbox\" class=\"pcp\" name=\"ftceItem\" value=\"").add(MappingForm.escape(ConfigExportUserService.encode(ref))).add("\"")
			.add(this.chosen.contains(ref) ? " checked" : "").add(" title=\"").add(t(pLocale, "configExport.parentAll")).add("\"/>");
		pWriter.add("<details").add(open ? " open" : "").add("><summary><b>").add(MappingForm.escape(pItem.path("label").asText())).add("</b> <span class=\"sub\">")
			.add(MappingForm.escape(pItem.path("detail").asText(""))).add(" · ").add(MappingForm.escape(pChildren.size() + " " + childKinds)).add("</span></summary><ul>");
		for (final JsonNode c : pChildren)
		{
			this.writeLeaf(pWriter, pModule, c, true);
		}
		pWriter.add("</ul></details></div>");
	}

	private void writeLeaf(final UserServicePaneWriter pWriter, final String pModule, final JsonNode pItem, final boolean pChild)
	{
		final String ref = PromotionEnvelope.ref(pModule, pItem.path("kind").asText(), pItem.path("key").asText());
		pWriter.add("<li data-text=\"").add(MappingForm.escape(ConfigExportUserService.searchText(pItem))).add("\"><label><input type=\"checkbox\" name=\"ftceItem\"")
			.add(pChild ? " class=\"pcc\"" : "").add(" value=\"").add(MappingForm.escape(ConfigExportUserService.encode(ref))).add("\"")
			.add(this.chosen.contains(ref) ? " checked" : "").add("/><span>").add(MappingForm.escape(pItem.path("label").asText())).add("</span>");
		final String detail = pItem.path("detail").asText("");
		if (!detail.isEmpty())
		{
			pWriter.add("<span class=\"sub\">").add(MappingForm.escape(detail)).add("</span>");
		}
		pWriter.add("</label></li>");
	}

	private static String searchText(final JsonNode pItem)
	{
		return (pItem.path("label").asText("") + " " + pItem.path("key").asText("") + " " + pItem.path("detail").asText("") + " " + pItem.path("group").asText(""))
			.toLowerCase(Locale.ROOT);
	}

	/**
	 * The picker's behaviour: a ticked item with items under it takes them (their boxes ticked and greyed), the whole configuration
	 * greys the list, the filter hides what does not match and opens what does, the count says what is ticked, Enter in the filter
	 * does not submit the screen; then the download and copy buttons.
	 */
	private static String script(final Locale pLocale)
	{
		return "(function(){var root=document.querySelector('.ftct');if(!root)return;var pick=document.getElementById('ftcePick');var whole=document.getElementById('ftceWhole');"
			+ "var chosen=document.getElementById('ftceChosen');var filter=document.getElementById('ftceFilter');"
			+ "var T={n:" + ConfigTransferStyles.js(Messages.get(ConfigExportUserService.class, pLocale, "configExport.chosen.none")) + ",w:"
			+ ConfigTransferStyles.js(Messages.get(ConfigExportUserService.class, pLocale, "configExport.chosen.whole")) + ",c:"
			+ ConfigTransferStyles.js(Messages.get(ConfigExportUserService.class, pLocale, "configExport.chosen.items")) + "};"
			+ "function sync(){var n=0;pick.querySelectorAll('.pc').forEach(function(pc){var p=pc.querySelector('input.pcp');var on=p.checked;"
			+ "pc.querySelectorAll('input.pcc').forEach(function(c){if(on)c.checked=true;c.disabled=on||whole.checked;});});"
			+ "pick.querySelectorAll('input[name=ftceItem]').forEach(function(i){if(!i.classList.contains('pcc'))i.disabled=whole.checked;if(i.checked&&!i.disabled)n++;});"
			+ "pick.classList.toggle('off',whole.checked);chosen.textContent=whole.checked?T.w:(n===0?T.n:T.c.replace('{0}',n));}"
			+ "pick.addEventListener('change',sync);whole.addEventListener('change',sync);"
			+ "function apply(){var q=filter.value.trim().toLowerCase();"
			+ "pick.querySelectorAll('.pc').forEach(function(pc){var hit=!q||pc.getAttribute('data-text').indexOf(q)>=0;var any=false;"
			+ "pc.querySelectorAll('li').forEach(function(li){var m=!q||hit||li.getAttribute('data-text').indexOf(q)>=0;li.style.display=m?'':'none';if(m&&q&&!hit)any=true;});"
			+ "pc.style.display=(hit||any)?'':'none';var d=pc.querySelector('details');if(d&&q)d.open=hit||any;});"
			+ "pick.querySelectorAll('details.pg').forEach(function(g){var any=false;g.querySelectorAll('li').forEach(function(li){var m=!q||li.getAttribute('data-text').indexOf(q)>=0;li.style.display=m?'':'none';any=any||m;});"
			+ "g.style.display=any?'':'none';if(q)g.open=any;});"
			+ "pick.querySelectorAll('details.pm').forEach(function(m){if(q)m.open=true;});}"
			+ "filter.addEventListener('input',apply);filter.addEventListener('keydown',function(e){if(e.key==='Enter')e.preventDefault();});"
			+ "document.getElementById('ftceClear').addEventListener('click',function(e){e.preventDefault();pick.querySelectorAll('input[type=checkbox]').forEach(function(i){i.checked=false;});whole.checked=false;sync();});"
			+ "sync();"
			+ "var t=document.getElementById('ftceText');if(!t)return;var done=document.getElementById('ftceDone');"
			+ "document.getElementById('ftceDownload').addEventListener('click',function(){var b=new Blob([t.value],{type:'application/json'});var a=document.createElement('a');"
			+ "a.href=URL.createObjectURL(b);a.download=t.getAttribute('data-file');document.body.appendChild(a);a.click();setTimeout(function(){URL.revokeObjectURL(a.href);a.remove();},1000);"
			+ "done.textContent=" + ConfigTransferStyles.js(Messages.get(ConfigExportUserService.class, pLocale, "configExport.downloaded")) + ";});"
			+ "document.getElementById('ftceCopy').addEventListener('click',function(){var ok=function(){done.textContent="
			+ ConfigTransferStyles.js(Messages.get(ConfigExportUserService.class, pLocale, "configExport.copied")) + ";};"
			+ "if(navigator.clipboard&&navigator.clipboard.writeText){navigator.clipboard.writeText(t.value).then(ok,function(){t.hidden=false;t.select();document.execCommand('copy');t.hidden=true;ok();});}"
			+ "else{t.hidden=false;t.select();document.execCommand('copy');t.hidden=true;ok();}});})();";
	}

	private void writeSummary(final UserServicePaneWriter pWriter, final Locale pLocale, final String pText)
	{
		int total = 0;
		for (final JsonNode section : this.file.path("sections"))
		{
			total += section.path("items").size();
		}
		pWriter.add("<div class=\"msg ok\"><b>").add(t(pLocale, "configExport.ready")).add("</b> ")
			.add(t(pLocale, "configExport.summaryModules", Integer.valueOf(total), Integer.valueOf(this.file.path("sections").size()))).add("</div>");
		pWriter.add("<div class=\"actions\"><button type=\"button\" class=\"ftct-btn primary\" id=\"ftceDownload\">").add(t(pLocale, "configExport.download"))
			.add("</button> <button type=\"button\" class=\"ftct-btn\" id=\"ftceCopy\">").add(t(pLocale, "configExport.copy"))
			.add("</button> <span class=\"done\" id=\"ftceDone\"></span></div>");
		pWriter.add("<textarea id=\"ftceText\" hidden readonly data-file=\"").add(MappingForm.escape(this.fileName())).add("\">").add(MappingForm.escape(pText)).add("</textarea>");
		if (!this.notFound.isEmpty())
		{
			pWriter.add("<div class=\"msg warn\">").add(t(pLocale, "configExport.dependenciesNotFound")).add(" ").add(MappingForm.escape(String.join(", ", this.notFound))).add("</div>");
		}
		for (final Map.Entry<String, JsonNode> e : this.answers.entrySet())
		{
			this.writeModuleResult(pWriter, pLocale, e.getKey(), e.getValue());
		}
		pWriter.add("<div class=\"hint\">").add(t(pLocale, "configExport.secretsHint")).add("</div>");
	}

	private void writeModuleResult(final UserServicePaneWriter pWriter, final Locale pLocale, final String pModule, final JsonNode pAnswer)
	{
		pWriter.add("<details class=\"res\" open><summary>").add(MappingForm.escape(this.moduleLabel(pModule)));
		if (PromotionHub.isError(pAnswer))
		{
			pWriter.add("</summary><div class=\"msg err\">").add(MappingForm.escape(PromotionHub.errorMessage(pAnswer))).add("</div></details>");
			return;
		}
		final JsonNode result = pAnswer;
		final JsonNode items = result.path("section").path("items");
		pWriter.add(" <span class=\"sub\">(").add(String.valueOf(items.size())).add(")</span></summary>");
		if (result.path("missing").size() > 0)
		{
			final List<String> m = new ArrayList<String>();
			for (final JsonNode x : result.path("missing"))
			{
				m.add(x.asText());
			}
			pWriter.add("<div class=\"msg warn\">").add(t(pLocale, "configExport.missing")).add(" ").add(MappingForm.escape(String.join(", ", m))).add("</div>");
		}
		final Map<String, String> secretsOf = new LinkedHashMap<String, String>();
		for (final JsonNode s : result.path("secrets"))
		{
			final List<String> names = new ArrayList<String>();
			for (final JsonNode n : s.path("names"))
			{
				names.add(n.asText());
			}
			secretsOf.put(s.path("kind").asText() + "\u0000" + s.path("key").asText(), String.join(", ", names));
		}
		pWriter.add("<div class=\"scroll\"><table class=\"ftct-table\"><thead><tr><th>").add(t(pLocale, "ct.col.item")).add("</th><th>").add(t(pLocale, "ct.col.kind"))
			.add("</th><th>").add(t(pLocale, "ct.col.secrets")).add("</th></tr></thead><tbody>");
		for (final JsonNode item : items)
		{
			final String secrets = secretsOf.get(item.path("kind").asText() + "\u0000" + item.path("key").asText());
			pWriter.add("<tr><td><b>").add(MappingForm.escape(item.path("label").asText())).add("</b>");
			if (!item.path("key").asText().equals(item.path("label").asText()))
			{
				pWriter.add("<div class=\"sub\">").add(MappingForm.escape(item.path("key").asText())).add("</div>");
			}
			pWriter.add("</td><td>").add(MappingForm.escape(this.kindLabel(pModule, item.path("kind").asText(), false))).add("</td><td>")
				.add(secrets == null ? t(pLocale, "ct.secret.none") : MappingForm.escape(secrets)).add("</td></tr>");
		}
		pWriter.add("</tbody></table></div></details>");
	}

	@Override
	public void validate(final UserServiceValidateContext<S> pContext)
	{
	}

	@Override
	public UserServiceEventOutcome processEventOutcome(final UserServiceProcessEventOutcomeContext<S> pContext, final UserServiceEventOutcome pOutcome)
	{
		return pOutcome;
	}
}
