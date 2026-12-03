package com.on.ebx.connect.ebx.ui;

import java.util.Locale;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.on.ebx.connect.core.Json;
import com.orchestranetworks.userservice.UserServicePaneWriter;

/** What the export and import screens share: their style, the action pills, a pretty JSON writer. */
final class ConfigTransferStyles
{
	static final String CSS = "<style>.ftct{font-size:12px;max-width:1100px}.ftct .hint{color:var(--ftc-muted,#5f6368);margin:4px 0 8px}"
		+ ".ftct fieldset{border:1px solid var(--ebx-table-border,#dadce0);border-radius:6px;padding:8px 12px;margin:8px 0}.ftct legend{font-weight:600;padding:0 4px}"
		+ ".ftct label.opt{display:block;margin:4px 0}.ftct label.blk{display:block;font-weight:600;margin:10px 0 3px}"
		+ ".ftct textarea.src{width:100%;min-height:180px;font-family:Menlo,Consolas,monospace;font-size:11px;padding:5px;box-sizing:border-box;border:1px solid var(--ebx-table-border,#dadce0);border-radius:4px}"
		+ ".ftct input[type=text]{font:inherit;padding:3px 5px;border:1px solid var(--ebx-table-border,#dadce0);border-radius:4px;width:100%;box-sizing:border-box}"
		+ ".ftct .msg{margin:8px 0;padding:8px 12px;border-radius:6px;background:var(--ftc-accent-soft,#e8f0fe);border:1px solid var(--ftc-accent-line,#c6dafc)}"
		+ ".ftct .msg.err{background:var(--ftc-bad-bg,#fce8e6);border-color:var(--ftc-bad-line,#f5c2c0);color:var(--ftc-bad,#c5221f)}"
		+ ".ftct .msg.warn{background:#fef7e0;border-color:#f9e2a6;color:#7a4f01}.ftct .msg.ok{background:#e6f4ea;border-color:#b7dfc1;color:#137333}"
		+ ".ftct .msg ul{margin:4px 0 0 18px;padding:0}.ftct h3{font-size:13px;margin:14px 0 6px}"
		+ ".ftct .scroll{overflow-x:auto}.ftct-table{border-collapse:collapse;width:100%}.ftct-table th,.ftct-table td{border-bottom:1px solid var(--ebx-table-border,#e3e3e3);padding:5px 8px;text-align:left;vertical-align:top}"
		+ ".ftct-table th{font-weight:600;background:var(--ftc-accent-soft,#f3f6fb)}.ftct .sub{color:var(--ftc-muted,#5f6368);font-size:11px;overflow-wrap:anywhere}"
		+ ".ftct .pill{display:inline-block;padding:1px 8px;border-radius:10px;font-size:11px;white-space:nowrap;background:#eceff1}"
		+ ".ftct .pill.created{background:#e6f4ea;color:#137333}.ftct .pill.updated{background:var(--ftc-accent-soft,#e8f0fe);color:var(--ftc-accent-ink,#1a56c4)}.ftct .pill.kept{background:#eceff1;color:#455a64}.ftct .pill.unchanged{background:#f1f3f4;color:#5f6368}"
		+ ".ftct .pill.refused{background:var(--ftc-bad-bg,#fce8e6);color:var(--ftc-bad,#c5221f)}"
		+ ".ftct .actions{margin:12px 0}.ftct-btn{font:inherit;padding:6px 14px;border-radius:4px;border:1px solid var(--ebx-table-border,#c4c7c5);background:#fff;cursor:pointer}"
		+ ".ftct-btn.primary{background:var(--ebx-button,#3931ec);border-color:var(--ebx-button,#3931ec);color:var(--ebx-button-text,#fff)}.ftct .done{color:#137333;margin-left:8px}"
		+ ".ftct details{margin:10px 0}.ftct pre{max-height:360px;overflow:auto;background:#f8f9fa;border:1px solid var(--ebx-table-border,#e3e3e3);padding:8px;font-size:11px;white-space:pre}"
		+ ".ftct-table td.ds{min-width:220px}"
		+ ".ftct .pickbar{display:flex;gap:10px;align-items:center;margin:8px 0}.ftct .pickbar input[type=text]{max-width:360px}"
		+ ".ftct .picklist{max-height:420px;overflow:auto;border:1px solid var(--ebx-table-border,#dadce0);border-radius:4px;padding:4px 8px}"
		+ ".ftct .picklist.off{opacity:.45}.ftct .pc{display:flex;gap:8px;align-items:flex-start;padding:4px 0;border-bottom:1px solid #f1f3f4}"
		// EBX gives checkboxes a top margin: each box is placed on the 17 px first line of its label, centred
		+ ".ftct .pc>input[type=checkbox]{margin:2px 0 0 0!important;flex:none}.ftct .pc details,.ftct .pc summary,.ftct .pc .pcl{margin:0;padding:0;line-height:17px}"
		+ ".ftct .pc details{flex:1;min-width:0}.ftct .pc summary{cursor:pointer}.ftct .pc ul{list-style:none;margin:4px 0 2px 4px;padding:0}.ftct .pc .pcl{flex:1}"
		+ ".ftct .pc li{padding:3px 0}.ftct .pc li label{display:grid;grid-template-columns:auto 1fr;column-gap:6px;align-items:center;line-height:17px;overflow-wrap:anywhere}"
		+ ".ftct .pc li label input[type=checkbox]{margin:0!important}.ftct .pc li label .sub{grid-column:2;grid-row:2}"
		+ ".ftct #ftceClear{color:var(--ftc-accent-ink,#1a56c4);text-decoration:underline}"
		+ ".ftct details.nofl>summary{margin:6px 0;cursor:pointer;color:var(--ftc-muted,#5f6368)}.ftct details.res>summary{cursor:pointer;font-weight:600;margin:10px 0 4px}"
		// one block per module, its items under it
		+ ".ftct details.pm{margin:2px 0;border-bottom:1px solid var(--ebx-table-border,#e3e3e3);padding:4px 0}.ftct details.pm>summary{cursor:pointer;padding:3px 0;line-height:17px}"
		+ ".ftct details.pm>.pc,.ftct details.pm>details.pg{margin-left:16px}.ftct details.pg{margin:4px 0}.ftct details.pg>summary{cursor:pointer;line-height:17px}"
		+ ".ftct details.pg ul{list-style:none;margin:4px 0 2px 4px;padding:0}.ftct details.pg li{padding:3px 0}"
		+ ".ftct details.pg li label{display:grid;grid-template-columns:auto 1fr;column-gap:6px;align-items:center;line-height:17px;overflow-wrap:anywhere}"
		+ ".ftct details.pg li label input[type=checkbox]{margin:0!important}.ftct details.pg li label .sub{grid-column:2;grid-row:2}</style>";

	private ConfigTransferStyles()
	{
	}

	/** The JSON text indented, for a file a person reads and compares. */
	static String pretty(final JsonNode pNode)
	{
		return Json.writePretty(pNode);
	}

	/** A text as a JavaScript string literal safe inside an inline script. */
	static String js(final String pText)
	{
		return Json.forScript(Json.write(TextNode.valueOf(pText == null ? "" : pText)));
	}

	static String pill(final Locale pLocale, final String pAction)
	{
		return "<span class=\"pill " + MappingForm.escape(pAction) + "\">" + ConfigTransferStyles.t(pLocale, "ct.action." + pAction) + "</span>";
	}

	private static String t(final Locale pLocale, final String pKey, final Object... pArgs)
	{
		return MappingForm.escape(Messages.get(ConfigTransferStyles.class, pLocale, pKey, pArgs));
	}
}
