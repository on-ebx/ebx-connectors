package com.on.ebx.connect.ebx.ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.management.ObjectName;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.on.ebx.connect.core.Json;
import com.on.ebx.connect.ebx.promotion.PromotionEnvelope;
import com.on.ebx.connect.ebx.promotion.PromotionHub;
import com.orchestranetworks.service.Session;
import com.orchestranetworks.ui.UIButtonSpecNavigation;
import com.orchestranetworks.ui.UIButtonSpecSubmit;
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
 * "Import from another environment": a file written by the export (one section per module, docs/PROMOTION.md; a file of the
 * Connectors-only export of 1.6 is read as the Connectors section) is first CHECKED, each section by its own module and without
 * writing: what it would create, update, keep or leave unchanged, the dataspaces it names, the secrets to enter afterwards. The
 * import then runs with the same text and the same choices, section after section in the order of the file's dependencies
 * (Connectors, Data Catalog, Layout Designer, then the others); it stops at the first section that fails, each section being all
 * or nothing. Existing items whose kind allows it are kept as they are by default (connections: their URL, user and properties
 * belong to this environment); each dataspace the file names can be changed to one of this instance, or left blank (generic).
 */
public final class ConfigImportUserService implements UserService<TableViewEntitySelection>
{
	private String text = "";
	private boolean keepExisting = true;
	/** Dataspace of the file → dataspace to write here, as the person set them. */
	private final Map<String, String> dataspaces = new LinkedHashMap<String, String>();
	/** Dataspaces the sections name, with whether each exists here ("" = generic), from the last check. */
	private final Map<String, Boolean> sourceDataspaces = new LinkedHashMap<String, Boolean>();
	/** Module → its answer to the last check or import (or an error object); a module of the file not installed here: absent. */
	private final Map<String, JsonNode> results = new LinkedHashMap<String, JsonNode>();
	/** Modules of the file, in import order. */
	private final List<String> modules = new ArrayList<String>();
	/** Modules of the file that have no provider here. */
	private final List<String> missingModules = new ArrayList<String>();
	/** Modules not run because an earlier section failed (import only). */
	private final List<String> notRun = new ArrayList<String>();
	private final Map<String, JsonNode> describes = new LinkedHashMap<String, JsonNode>();
	private boolean dryRun;
	private boolean ran;
	private String checkedSignature;
	private boolean imported;
	private String error;

	@Override
	public void setupObjectContext(final UserServiceSetupObjectContext<TableViewEntitySelection> pContext, final UserServiceObjectContextBuilder pBuilder)
	{
		// plain HTML fields, read back from the request
	}

	@Override
	public void setupDisplay(final UserServiceSetupDisplayContext<TableViewEntitySelection> pContext, final UserServiceDisplayConfigurator pConfigurator)
	{
		final Locale locale = pContext.getSession().getLocale();
		pConfigurator.setTitle(Messages.get(ConfigImportUserService.class, locale, "configImport.title"));
		final UIButtonSpecSubmit check = pConfigurator.newSubmitButton(Messages.get(ConfigImportUserService.class, locale, "configImport.check"), new UserServiceEvent()
		{
			@Override
			public UserServiceEventOutcome processEvent(final UserServiceEventContext pEventContext)
			{
				ConfigImportUserService.this.read(pEventContext);
				ConfigImportUserService.this.run(pEventContext.getSession(), true);
				return null;
			}
		});
		check.setId("ftciCheck");
		final List<UIButtonSpecSubmit> left = new ArrayList<UIButtonSpecSubmit>();
		left.add(check);
		if (this.mayImport())
		{
			final UIButtonSpecSubmit run = pConfigurator.newSubmitButton(Messages.get(ConfigImportUserService.class, locale, "configImport.import"), new UserServiceEvent()
			{
				@Override
				public UserServiceEventOutcome processEvent(final UserServiceEventContext pEventContext)
				{
					ConfigImportUserService.this.read(pEventContext);
					if (!ConfigImportUserService.this.signature().equals(ConfigImportUserService.this.checkedSignature))
					{
						// the text or a choice changed since the check: check again, never import what was not checked
						ConfigImportUserService.this.run(pEventContext.getSession(), true);
						ConfigImportUserService.this.error = Messages.get(ConfigImportUserService.class, pEventContext.getSession().getLocale(), "configImport.changedSinceCheck");
						return null;
					}
					ConfigImportUserService.this.run(pEventContext.getSession(), false);
					return null;
				}
			});
			run.setId("ftciImport");
			left.add(run);
		}
		final UIButtonSpecNavigation close = pConfigurator.newCloseButton();
		close.setAskBeforeLeavingModifiedForm(false);
		pConfigurator.setLeftButtons(left.toArray(new UIButtonSpecSubmit[left.size()]));
		pConfigurator.setRightButtons(close);
		pConfigurator.setContent(new UserServicePane()
		{
			@Override
			public void writePane(final UserServicePaneContext pPaneContext, final UserServicePaneWriter pWriter)
			{
				ThemeTokens.write(pWriter, pPaneContext);
				ConfigImportUserService.this.write(pWriter, pPaneContext.getSession().getLocale());
			}
		});
	}

	/** An import is offered right after a check in which no section refused the whole, and not after the import itself. */
	private boolean mayImport()
	{
		if (!this.ran || !this.dryRun || this.checkedSignature == null || this.imported || this.results.isEmpty())
		{
			return false;
		}
		for (final JsonNode r : this.results.values())
		{
			if (ConfigImportUserService.failed(r))
			{
				return false;
			}
		}
		return true;
	}

	/** A section answer that writes nothing: the provider refused the call, or the check or import said {@code error}. */
	static boolean failed(final JsonNode pAnswer)
	{
		return pAnswer == null || PromotionHub.isError(pAnswer) || pAnswer.hasNonNull("error") && !pAnswer.path("error").isObject()
			&& !pAnswer.path("error").asText("").isEmpty();
	}

	private static String failure(final JsonNode pAnswer)
	{
		return PromotionHub.isError(pAnswer) ? PromotionHub.errorMessage(pAnswer) : pAnswer.path("error").asText("");
	}

	private void read(final UserServiceEventContext pContext)
	{
		final String value = pContext.getParameter("ftciText");
		this.text = value == null ? "" : value.trim();
		this.keepExisting = !"update".equals(pContext.getParameter("ftciConnections"));
		this.dataspaces.clear();
		for (int i = 0; i < 500; i++)
		{
			final String source = pContext.getParameter("ftciDsSrc" + i);
			if (source == null)
			{
				break;
			}
			final String target = pContext.getParameter("ftciDs" + i);
			this.dataspaces.put(source, target == null ? "" : target.trim());
		}
	}

	/** The text and the choices an import would use: an import runs only when they are those of the last check. */
	String signature()
	{
		final StringBuilder out = new StringBuilder();
		out.append(this.keepExisting).append('\u0000');
		for (final Map.Entry<String, String> e : this.changes().entrySet())
		{
			out.append(e.getKey()).append('=').append(e.getValue()).append('\u0000');
		}
		return out.append(Integer.toHexString(this.text.hashCode())).append(':').append(this.text.length()).append('\u0000').append(this.text).toString();
	}

	/** The options every section receives. */
	private ObjectNode options()
	{
		final ObjectNode options = Json.object();
		options.put("keepExisting", this.keepExisting);
		final ObjectNode ds = options.putObject("dataspaces");
		for (final Map.Entry<String, String> e : this.changes().entrySet())
		{
			ds.put(e.getKey(), e.getValue());
		}
		return options;
	}

	private void run(final Session pSession, final boolean pDryRun)
	{
		this.error = null;
		this.results.clear();
		this.modules.clear();
		this.missingModules.clear();
		this.notRun.clear();
		this.ran = false;
		this.imported = false;
		this.dryRun = pDryRun;
		if (pDryRun)
		{
			this.checkedSignature = null;
		}
		final Locale locale = pSession.getLocale();
		if (this.text.isEmpty())
		{
			this.error = Messages.get(ConfigImportUserService.class, locale, "configImport.empty");
			return;
		}
		final JsonNode parsed;
		try
		{
			parsed = Json.parse(this.text);
		}
		catch (final Exception ex)
		{
			this.error = Messages.get(ConfigImportUserService.class, locale, "configImport.notJson", ex.getMessage());
			return;
		}
		final Map<String, JsonNode> sections = PromotionEnvelope.sections(parsed);
		if (sections == null || sections.isEmpty())
		{
			this.error = Messages.get(ConfigImportUserService.class, locale, "configImport.notAFile");
			return;
		}
		final PromotionHub hub = new PromotionHub(pSession);
		final Map<String, ObjectName> providers = hub.providers();
		this.describes.clear();
		final ObjectNode options = this.options();
		boolean stopped = false;
		final Map<String, String> previous = new LinkedHashMap<String, String>(this.dataspaces);
		if (pDryRun)
		{
			this.sourceDataspaces.clear();
		}
		for (final Map.Entry<String, JsonNode> e : sections.entrySet())
		{
			final String module = e.getKey();
			this.modules.add(module);
			final ObjectName provider = providers.get(module);
			if (provider == null)
			{
				this.missingModules.add(module);
				continue;
			}
			final JsonNode describe = hub.call(provider, "describe", null);
			if (!PromotionHub.isError(describe))
			{
				this.describes.put(module, describe);
			}
			if (stopped)
			{
				this.notRun.add(module);
				continue;
			}
			final ObjectNode params = Json.object();
			params.set("section", e.getValue());
			params.set("options", options);
			final JsonNode answer = hub.call(provider, pDryRun ? "check" : "import", params);
			this.results.put(module, answer);
			if (pDryRun)
			{
				for (final JsonNode d : answer.path("dataspaces"))
				{
					final String name = d.path("name").asText("");
					if (!this.sourceDataspaces.containsKey(name))
					{
						this.sourceDataspaces.put(name, Boolean.valueOf(d.path("exists").asBoolean(false)));
					}
				}
			}
			else if (ConfigImportUserService.failed(answer))
			{
				// each section is all or nothing; what follows may depend on it
				stopped = true;
			}
		}
		if (pDryRun)
		{
			// a target for each dataspace of the file: itself unless the person changed it
			this.dataspaces.clear();
			for (final String source : this.sourceDataspaces.keySet())
			{
				if (!source.isEmpty())
				{
					this.dataspaces.put(source, previous.containsKey(source) ? previous.get(source) : source);
				}
			}
		}
		this.ran = true;
		if (pDryRun)
		{
			this.checkedSignature = this.mayImportAfterRun() ? this.signature() : null;
		}
		else
		{
			this.imported = !stopped && !this.results.isEmpty();
			this.checkedSignature = null;
		}
	}

	private boolean mayImportAfterRun()
	{
		if (this.results.isEmpty())
		{
			return false;
		}
		for (final JsonNode r : this.results.values())
		{
			if (ConfigImportUserService.failed(r))
			{
				return false;
			}
		}
		return true;
	}

	private static String t(final Locale pLocale, final String pKey, final Object... pArgs)
	{
		return MappingForm.escape(Messages.get(ConfigImportUserService.class, pLocale, pKey, pArgs));
	}

	private String moduleLabel(final String pModule)
	{
		final JsonNode d = this.describes.get(pModule);
		return d == null ? pModule : d.path("label").asText(pModule);
	}

	private String kindLabel(final String pModule, final String pKind)
	{
		final JsonNode d = this.describes.get(pModule);
		if (d != null)
		{
			for (final JsonNode k : d.path("kinds"))
			{
				if (pKind.equals(k.path("kind").asText()))
				{
					return k.path("label").asText(pKind);
				}
			}
		}
		return pKind;
	}

	private void write(final UserServicePaneWriter pWriter, final Locale pLocale)
	{
		pWriter.add(ConfigTransferStyles.CSS).add("<div class=\"ftct\">");
		pWriter.add("<p class=\"hint\">").add(t(pLocale, "configImport.hint")).add("</p>");
		if (this.error != null)
		{
			pWriter.add("<div class=\"msg err\">").add(MappingForm.escape(this.error)).add("</div>");
		}
		if (this.ran)
		{
			this.writeReport(pWriter, pLocale);
		}
		pWriter.add("<label class=\"blk\" for=\"ftciFile\">").add(t(pLocale, "configImport.file")).add("</label>");
		pWriter.add("<input type=\"file\" id=\"ftciFile\" accept=\".json,application/json\"/> <span class=\"sub\" id=\"ftciFileInfo\"></span>");
		pWriter.add("<label class=\"blk\" for=\"ftciText\">").add(t(pLocale, "configImport.text")).add("</label>");
		pWriter.add("<textarea class=\"src\" id=\"ftciText\" name=\"ftciText\" spellcheck=\"false\">").add(MappingForm.escape(this.text)).add("</textarea>");
		pWriter.add("<fieldset><legend>").add(t(pLocale, "configImport.existing")).add("</legend>");
		pWriter.add("<label class=\"opt\"><input type=\"radio\" name=\"ftciConnections\" value=\"keep\"").add(this.keepExisting ? " checked" : "").add("/> ")
			.add(t(pLocale, "configImport.existing.keep")).add("</label>");
		pWriter.add("<label class=\"opt\"><input type=\"radio\" name=\"ftciConnections\" value=\"update\"").add(this.keepExisting ? "" : " checked").add("/> ")
			.add(t(pLocale, "configImport.existing.update")).add("</label></fieldset>");
		if (!this.sourceDataspaces.isEmpty())
		{
			pWriter.add("<fieldset><legend>").add(t(pLocale, "configImport.dataspaces")).add("</legend><div class=\"hint\">").add(t(pLocale, "configImport.dataspaces.hint"))
				.add("</div><table class=\"ftct-table\"><thead><tr><th>").add(t(pLocale, "ct.col.inFile")).add("</th><th>").add(t(pLocale, "ct.col.here")).add("</th></tr></thead><tbody>");
			int i = 0;
			for (final Map.Entry<String, Boolean> e : this.sourceDataspaces.entrySet())
			{
				final String source = e.getKey();
				if (source.isEmpty())
				{
					pWriter.add("<tr><td>").add(t(pLocale, "configImport.dataspace.generic")).add("</td><td class=\"ds\">").add(t(pLocale, "configImport.dataspace.genericStays")).add("</td></tr>");
					continue;
				}
				final String target = this.dataspaces.containsKey(source) ? this.dataspaces.get(source) : source;
				pWriter.add("<tr><td><b>").add(MappingForm.escape(source)).add("</b><div class=\"sub\">")
					.add(e.getValue().booleanValue() ? t(pLocale, "configImport.dataspace.exists") : t(pLocale, "configImport.dataspace.missing")).add("</div></td><td class=\"ds\">")
					.add("<input type=\"hidden\" name=\"ftciDsSrc").add(String.valueOf(i)).add("\" value=\"").add(MappingForm.escape(source)).add("\"/>")
					.add("<input type=\"text\" name=\"ftciDs").add(String.valueOf(i)).add("\" value=\"").add(MappingForm.escape(target)).add("\" placeholder=\"")
					.add(t(pLocale, "configImport.dataspace.blank")).add("\"/></td></tr>");
				i++;
			}
			pWriter.add("</tbody></table></fieldset>");
		}
		pWriter.add("</div>");
		pWriter.add("<script>(function(){var f=document.getElementById('ftciFile');var t=document.getElementById('ftciText');var info=document.getElementById('ftciFileInfo');if(!f||!t)return;"
			+ "f.addEventListener('change',function(){var file=f.files&&f.files[0];if(!file)return;var r=new FileReader();r.onload=function(){t.value=String(r.result||'');"
			+ "info.textContent=file.name+' \\u00b7 '+Math.round(file.size/1024)+' KB';};r.onerror=function(){info.textContent=" + ConfigTransferStyles.js(Messages.get(ConfigImportUserService.class, pLocale, "configImport.fileUnreadable"))
			+ ";};r.readAsText(file,'UTF-8');});"
			// Enter in a field must not submit the screen
			+ "document.addEventListener('keydown',function(e){if(e.key==='Enter'&&e.target&&e.target.tagName==='INPUT'&&e.target.type==='text'&&e.target.closest('.ftct')){e.preventDefault();}},true);})();</script>");
	}

	private void writeReport(final UserServicePaneWriter pWriter, final Locale pLocale)
	{
		final boolean blocked = !this.mayImportAfterRun();
		if (this.dryRun)
		{
			pWriter.add("<div class=\"msg").add(blocked ? " err" : "").add("\"><b>").add(t(pLocale, blocked ? "configImport.checkRefused" : "configImport.checked")).add("</b>");
			if (!blocked)
			{
				pWriter.add("<div>").add(t(pLocale, "configImport.nextStep")).add("</div>");
			}
			pWriter.add("</div>");
		}
		else
		{
			pWriter.add("<div class=\"msg ").add(this.imported ? "ok" : "err").add("\"><b>").add(t(pLocale, this.imported ? "configImport.done" : "configImport.importFailed"))
				.add("</b></div>");
		}
		if (!this.missingModules.isEmpty())
		{
			pWriter.add("<div class=\"msg warn\">").add(t(pLocale, "configImport.modulesMissing", String.join(", ", this.missingModules))).add("</div>");
		}
		if (!this.notRun.isEmpty())
		{
			pWriter.add("<div class=\"msg warn\">").add(t(pLocale, "configImport.notRun", String.join(", ", this.notRun))).add("</div>");
		}
		for (final Map.Entry<String, JsonNode> e : this.results.entrySet())
		{
			this.writeSection(pWriter, pLocale, e.getKey(), e.getValue());
		}
	}

	private void writeSection(final UserServicePaneWriter pWriter, final Locale pLocale, final String pModule, final JsonNode pAnswer)
	{
		final Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
		for (final JsonNode item : pAnswer.path("items"))
		{
			final String action = item.path("action").asText("");
			counts.put(action, Integer.valueOf(counts.containsKey(action) ? counts.get(action).intValue() + 1 : 1));
		}
		final List<String> summary = new ArrayList<String>();
		for (final String action : new String[] { "created", "updated", "unchanged", "kept", "refused" })
		{
			if (counts.containsKey(action))
			{
				summary.add(counts.get(action) + " " + Messages.get(ConfigImportUserService.class, pLocale, "ct.action." + action).toLowerCase(pLocale));
			}
		}
		pWriter.add("<details class=\"res\" open><summary>").add(MappingForm.escape(this.moduleLabel(pModule))).add(" <span class=\"sub\">")
			.add(MappingForm.escape(String.join(" · ", summary))).add("</span></summary>");
		if (ConfigImportUserService.failed(pAnswer))
		{
			pWriter.add("<div class=\"msg err\">").add(MappingForm.escape(ConfigImportUserService.failure(pAnswer))).add("</div>");
		}
		final JsonNode warnings = pAnswer.path("warnings");
		if (warnings.size() > 0)
		{
			pWriter.add("<div class=\"msg warn\"><b>").add(t(pLocale, "configImport.warnings")).add("</b><ul>");
			for (final JsonNode w : warnings)
			{
				pWriter.add("<li>").add(MappingForm.escape(w.asText())).add("</li>");
			}
			pWriter.add("</ul></div>");
		}
		final JsonNode secrets = pAnswer.path("secretsToEnter");
		if (secrets.size() > 0)
		{
			final List<String> ids = new ArrayList<String>();
			for (final JsonNode s : secrets)
			{
				ids.add(s.asText());
			}
			pWriter.add("<div class=\"msg warn\">").add(t(pLocale, this.dryRun ? "configImport.secretsWillBeNeeded" : "configImport.secretsToEnter", String.join(", ", ids))).add("</div>");
		}
		if (pAnswer.path("items").size() > 0)
		{
			pWriter.add("<div class=\"scroll\"><table class=\"ftct-table\"><thead><tr><th>").add(t(pLocale, "ct.col.action")).add("</th><th>").add(t(pLocale, "ct.col.item"))
				.add("</th><th>").add(t(pLocale, "ct.col.kind")).add("</th><th>").add(t(pLocale, "ct.col.note")).add("</th></tr></thead><tbody>");
			for (final JsonNode item : pAnswer.path("items"))
			{
				final String key = item.path("key").asText();
				final String label = item.path("label").asText(key);
				pWriter.add("<tr><td>").add(ConfigTransferStyles.pill(pLocale, item.path("action").asText())).add("</td><td><b>").add(MappingForm.escape(label)).add("</b>");
				if (!key.equals(label))
				{
					pWriter.add("<div class=\"sub\">").add(MappingForm.escape(key)).add("</div>");
				}
				pWriter.add("</td><td>").add(MappingForm.escape(this.kindLabel(pModule, item.path("kind").asText()))).add("</td><td class=\"sub\">")
					.add(MappingForm.escape(item.path("note").asText(""))).add("</td></tr>");
			}
			pWriter.add("</tbody></table></div>");
		}
		pWriter.add("</details>");
	}

	private Map<String, String> changes()
	{
		final Map<String, String> out = new LinkedHashMap<String, String>();
		for (final Map.Entry<String, String> e : this.dataspaces.entrySet())
		{
			if (!e.getKey().equals(e.getValue()))
			{
				out.put(e.getKey(), e.getValue());
			}
		}
		return out;
	}

	@Override
	public void validate(final UserServiceValidateContext<TableViewEntitySelection> pContext)
	{
	}

	@Override
	public UserServiceEventOutcome processEventOutcome(final UserServiceProcessEventOutcomeContext<TableViewEntitySelection> pContext, final UserServiceEventOutcome pOutcome)
	{
		return pOutcome;
	}
}
