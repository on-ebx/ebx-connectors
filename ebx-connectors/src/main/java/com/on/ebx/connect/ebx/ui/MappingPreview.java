package com.on.ebx.connect.ebx.ui;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

import com.on.ebx.connect.core.PreviewPrivacy;
import com.on.ebx.connect.ebx.DatasetLocator;
import com.onwbp.adaptation.Adaptation;
import com.onwbp.adaptation.AdaptationTable;
import com.onwbp.adaptation.Request;
import com.onwbp.adaptation.RequestResult;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.schema.Path;
import com.orchestranetworks.schema.SchemaNode;
import com.orchestranetworks.service.Session;

/**
 * Sample rows of the table a mapping applies to, on the mapping form's home tab (2026-10-14). Closed by default
 * ({@link PreviewPrivacy#mode()}). Nothing is shown until the record is saved (a mapping being created has no table yet), the
 * read uses the user's session (hidden datasets, tables and fields stay hidden), columns the data catalog classifies as
 * confidential or personal are masked ({@link PreviewPrivacy}), masked values never reach the page (no tooltip, no
 * attribute), and every display is logged.
 * <p>
 * The columns are the first {@value #COLUMNS} simple fields of the table in model order, fields inside groups included
 * (a table whose fields all sit in groups would otherwise show nothing). A mapping whose dataspace is empty is previewed
 * when exactly one dataspace serves its dataset, as a table-scoped run resolves it ({@link DatasetLocator}).
 */
public final class MappingPreview
{
	static final int ROWS = 5;
	static final int COLUMNS = 8;
	private static final int CELL_CHARS = 120;
	/** Fields looked at before permissions hide some: a few more than are shown. */
	private static final int CANDIDATES = 32;
	private static final int MAX_DEPTH = 4;
	/** Shown for a value that has no text (see {@link #plain}). */
	static final String UNREADABLE = "\u2026";

	private MappingPreview()
	{
	}

	/** Styles of the sample table (the service pane does not inherit the form's). */
	static String styles()
	{
		return "<style>.ftmfHint{color:#5f6368;font-size:12px;margin:4px 0 6px}.ftmfMuted{color:#5f6368;font-style:italic}"
			+ ".ftmfPreviewWrap{overflow-x:auto;max-width:100%;margin:4px 0 6px}"
			+ ".ftmfPreview{border-collapse:collapse;font-size:12px;min-width:480px}"
			+ ".ftmfPreview th,.ftmfPreview td{border:1px solid #dadce0;padding:4px 8px;text-align:left;vertical-align:top;max-width:320px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}"
			+ ".ftmfPreview th{background:#f1f3f4;font-weight:600;color:#202124}.ftmfPreview th.ftmpMasked{color:#a50e0e}"
			+ ".ftmfPreview td.ftmpMasked{color:#5f6368;font-family:monospace}.ftmfPreview td.ftmfNull{color:#9aa0a6}"
			+ ".ftmpNote{color:#a50e0e;font-size:12px;margin:2px 0}</style>";
	}

	/** The rows of the mapping's table as HTML (never throws; a problem becomes a short message). */
	static String render(final Locale pLocale, final Session pSession, final Adaptation pMapping)
	{
		final StringBuilder out = new StringBuilder();
		final PreviewPrivacy.Mode mode = PreviewPrivacy.mode();
		if (mode == PreviewPrivacy.Mode.OFF)
		{
			return MappingPreview.message(MappingPreview.text(pLocale, "form.preview.off"));
		}
		final String dataspace = MappingPreview.trim(pMapping.getString(Path.parse("./dataspace")));
		final String datasetName = MappingPreview.trim(pMapping.getString(Path.parse("./dataset")));
		final String tablePath = MappingPreview.trim(pMapping.getString(Path.parse("./tablePath")));
		if (datasetName.isEmpty() || tablePath.isEmpty())
		{
			return MappingPreview.message(MappingPreview.text(pLocale, "form.preview.incomplete"));
		}
		RequestResult result = null;
		try
		{
			final Repository repository = pMapping.getHome().getRepository();
			// a named dataspace: that one only; an empty one (a generic mapping): the single dataspace that serves the dataset,
			// and nothing when several do, as for a table-scoped run
			final DatasetLocator.Location location = DatasetLocator.locate(repository, dataspace.isEmpty() ? null : dataspace, datasetName, tablePath);
			if (location.isDataspaceMissing())
			{
				return MappingPreview.message(Messages.get(MappingForm.class, pLocale, "form.preview.noDataspace", dataspace));
			}
			final Adaptation dataset = location.getDataset();
			if (dataset == null && dataspace.isEmpty())
			{
				return MappingPreview.message(Messages.get(MappingForm.class, pLocale, "form.preview.unresolved",
					String.valueOf(location.failure(dataspace, datasetName, tablePath))));
			}
			if (dataset == null || pSession == null || pSession.getPermissions().getAdaptationAccessPermission(dataset).isHidden())
			{
				return MappingPreview.message(Messages.get(MappingForm.class, pLocale, "form.preview.noDataset", datasetName, dataspace));
			}
			final String resolvedDataspace = dataset.getHome().getKey().getName();
			final AdaptationTable table = dataset.getTable(Path.parse(tablePath));
			if (table == null || pSession.getPermissions().getNodeAccessPermission(table.getTableNode(), dataset).isHidden())
			{
				return MappingPreview.message(Messages.get(MappingForm.class, pLocale, "form.preview.noTable", tablePath));
			}
			final String ebxTable = PreviewPrivacy.ebxTable(resolvedDataspace, datasetName, tablePath);
			final PreviewPrivacy privacy = new PreviewPrivacy(repository);
			final List<SchemaNode> columns = new ArrayList<SchemaNode>();
			final List<Boolean> masked = new ArrayList<Boolean>();
			final List<String> maskedNames = new ArrayList<String>();
			final List<SchemaNode> fields = new ArrayList<SchemaNode>();
			MappingPreview.collectFields(table.getTableOccurrenceRootNode(), fields, 0);
			for (final SchemaNode node : fields)
			{
				if (columns.size() >= MappingPreview.COLUMNS)
				{
					break;
				}
				if (pSession.getPermissions().getNodeAccessPermission(node, dataset).isHidden())
				{
					continue;
				}
				final boolean hide = mode != PreviewPrivacy.Mode.FULL && privacy.classify(ebxTable, node, pLocale).isMasked();
				columns.add(node);
				masked.add(Boolean.valueOf(hide));
				if (hide)
				{
					maskedNames.add(node.getLabel(pLocale));
				}
			}
			final Request request = table.createRequest();
			request.setSession(pSession);
			request.setFetchSize(MappingPreview.ROWS);
			result = request.execute();
			final List<Adaptation> rows = new ArrayList<Adaptation>();
			for (Adaptation row = result.nextAdaptation(); row != null && rows.size() < MappingPreview.ROWS; row = result.nextAdaptation())
			{
				rows.add(row);
			}
			if (rows.isEmpty())
			{
				return MappingPreview.message(Messages.get(MappingForm.class, pLocale, "form.preview.empty", tablePath));
			}
			final String maskedLabel = MappingPreview.text(pLocale, "form.preview.maskedHeader");
			out.append("<div class=\"ftmfPreviewWrap\"><table class=\"ftmfPreview\"><thead><tr>");
			for (int c = 0; c < columns.size(); c++)
			{
				final boolean hide = masked.get(c).booleanValue();
				out.append(hide ? "<th class=\"ftmpMasked\">" : "<th>").append(MappingForm.escape(columns.get(c).getLabel(pLocale)));
				if (hide)
				{
					out.append(" (").append(MappingForm.escape(maskedLabel)).append(')');
				}
				out.append("</th>");
			}
			out.append("</tr></thead><tbody>");
			for (final Adaptation row : rows)
			{
				out.append("<tr>");
				for (int c = 0; c < columns.size(); c++)
				{
					final SchemaNode column = columns.get(c);
					final String raw = pSession.getPermissions().getNodeAccessPermission(column, row).isHidden() ? PreviewPrivacy.MASK
						: MappingPreview.cell(column, row.get(column.getPathInAdaptation()));
					if (raw == null)
					{
						out.append("<td class=\"ftmfNull\"></td>");
					}
					else if (masked.get(c).booleanValue())
					{
						// the clear value never reaches the page: no title, no data attribute
						out.append("<td class=\"ftmpMasked\">").append(MappingForm.escape(PreviewPrivacy.mask(raw))).append("</td>");
					}
					else
					{
						out.append("<td title=\"").append(MappingForm.escape(raw)).append("\">").append(MappingForm.escape(MappingPreview.shorten(raw))).append("</td>");
					}
				}
				out.append("</tr>");
			}
			out.append("</tbody></table></div>");
			if (!maskedNames.isEmpty())
			{
				out.append("<div class=\"ftmpNote\">").append(MappingForm.escape(Messages.get(MappingForm.class, pLocale, "form.preview.masked",
					String.valueOf(maskedNames.size()), MappingPreview.join(maskedNames)))).append("</div>");
			}
			else if (mode == PreviewPrivacy.Mode.FULL)
			{
				out.append("<div class=\"ftmpNote\">").append(MappingForm.escape(MappingPreview.text(pLocale, "form.preview.unmasked"))).append("</div>");
			}
			out.append("<div class=\"ftmfHint\">").append(MappingForm.escape(Messages.get(MappingForm.class, pLocale, "form.preview.footer",
				String.valueOf(rows.size()), resolvedDataspace, datasetName, tablePath))).append("</div>");
			PreviewPrivacy.audit(pSession, ebxTable, pMapping.getOccurrencePrimaryKey().format(), rows.size(), maskedNames.size(), mode);
			return out.toString();
		}
		catch (final RuntimeException ex)
		{
			return MappingPreview.message(Messages.get(MappingForm.class, pLocale, "form.preview.error", ex.getClass().getSimpleName()));
		}
		finally
		{
			if (result != null)
			{
				result.close();
			}
		}
	}

	static String text(final Locale pLocale, final String pKey)
	{
		return Messages.get(MappingForm.class, pLocale, pKey);
	}

	private static String message(final String pText)
	{
		return "<div class=\"ftmfMuted\">" + MappingForm.escape(pText) + "</div>";
	}

	private static String trim(final String pValue)
	{
		return pValue == null ? "" : pValue.trim();
	}

	private static String join(final List<String> pNames)
	{
		final StringBuilder b = new StringBuilder();
		for (final String n : pNames)
		{
			if (b.length() > 0)
			{
				b.append(", ");
			}
			b.append(n);
		}
		return b.toString();
	}

	/**
	 * The simple fields under {@code pParent} in model order, going down into groups (a complex node that is not itself a
	 * value and occurs once); a list of groups, an association or a computed selection is left out, and so is a complex
	 * node held as ONE value (a file or picture of the Digital Asset Manager, a group with its own access): it has no text
	 * to show, and printed as it is it read {@code ...MediaType@1a2b3c}. Bounded: it stops once enough candidates are found,
	 * and at {@value #MAX_DEPTH} levels.
	 */
	static void collectFields(final SchemaNode pParent, final List<SchemaNode> pOut, final int pDepth)
	{
		if (pParent == null || pDepth > MappingPreview.MAX_DEPTH)
		{
			return;
		}
		for (final SchemaNode node : pParent.getNodeChildren())
		{
			if (pOut.size() >= MappingPreview.CANDIDATES)
			{
				return;
			}
			if (node.isAssociationNode() || node.isSelectNode())
			{
				continue;
			}
			if (node.isTerminalValue())
			{
				if (!node.isComplex())
				{
					pOut.add(node);
				}
			}
			else if (node.isComplex() && node.getMaxOccurs() == 1)
			{
				MappingPreview.collectFields(node, pOut, pDepth + 1);
			}
		}
	}

	/** The value as the model writes it (a date as 2026-11-12, not as java.util.Date prints it); a list joins its items. */
	private static String cell(final SchemaNode pNode, final Object pValue)
	{
		if (pValue == null)
		{
			return null;
		}
		if (pValue instanceof Collection)
		{
			final StringBuilder text = new StringBuilder();
			for (final Object item : (Collection<?>) pValue)
			{
				if (text.length() > 0)
				{
					text.append(", ");
				}
				text.append(item == null ? "" : MappingPreview.format(pNode, item));
			}
			return text.toString();
		}
		return MappingPreview.format(pNode, pValue);
	}

	/**
	 * The text of a value the node could not format: its own text for a text, a number, a boolean or a date, and a
	 * placeholder for anything else, whose {@code toString} is a class name and an address, never something to read.
	 */
	static String plain(final Object pValue)
	{
		if (pValue instanceof CharSequence || pValue instanceof Number || pValue instanceof Boolean || pValue instanceof java.util.Date)
		{
			return String.valueOf(pValue);
		}
		return MappingPreview.UNREADABLE;
	}

	private static String format(final SchemaNode pNode, final Object pValue)
	{
		try
		{
			final String text = pNode.formatToXsString(pValue);
			return text == null ? MappingPreview.plain(pValue) : text;
		}
		catch (final RuntimeException ex)
		{
			return MappingPreview.plain(pValue);
		}
	}

	private static String shorten(final String pValue)
	{
		return pValue.length() <= MappingPreview.CELL_CHARS ? pValue : pValue.substring(0, MappingPreview.CELL_CHARS - 1) + "\u2026";
	}
}
