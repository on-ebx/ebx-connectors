package com.on.ebx.connect.core;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import com.onwbp.adaptation.Adaptation;
import com.onwbp.adaptation.AdaptationTable;
import com.onwbp.adaptation.PrimaryKey;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.schema.Path;
import com.orchestranetworks.schema.SchemaNode;
import com.orchestranetworks.service.Session;

/**
 * Personal-data protection of the sample rows shown by the mapping form (2026-10-14).
 * <p>
 * The preview is <b>closed by default</b>, like every function that arrived after the October release (decision of
 * 2026-11-12, see {@link PreviewFeatures}): {@code -Debx.connectors.mappingPreview=off|masked|full}, default {@code off},
 * and a value that is none of the three is read as {@code off}. An administrator opens it with {@code masked}.
 * <p>
 * The rows are read with the user's own session, so the preview never shows a value the user could not open in the
 * table itself. The masking is a second layer on top of those permissions, and it is NOT the rule of
 * {@link CatalogPreview} (which previews source data and masks whatever is not classified):
 * <ol>
 * <li>a column the data catalog knows is masked when its sensitivity is set to anything but PUBLIC or INTERNAL, or when
 * one of its tags is personal data or classified above INTERNAL;</li>
 * <li>a column the catalog knows but has not classified (empty sensitivity, no such tag) is shown;</li>
 * <li>a column the catalog does not know is shown, unless {@code -Debx.connectors.mappingPreview.nameRules=true}: then a
 * column whose name or label looks like personal data (e-mail, phone, birth date, address, IBAN, national id...) is masked;</li>
 * <li>when the classification cannot be read (an error, or tags whose table is not readable), the column is masked:
 * what is not known is not shown.</li>
 * </ol>
 * {@code full} shows every column in clear. Every display of sample data is written to the kernel log
 * ({@link #audit}), so that access to the data can be audited.
 */
public final class PreviewPrivacy
{
	public enum Mode
	{
		OFF, MASKED, FULL
	}

	/** Whether a column is masked, and why (shown to the user, never the value itself). */
	public static final class Decision
	{
		private final boolean masked;
		private final String reason;

		Decision(final boolean pMasked, final String pReason)
		{
			this.masked = pMasked;
			this.reason = pReason;
		}

		public boolean isMasked()
		{
			return this.masked;
		}

		public String getReason()
		{
			return this.reason;
		}
	}

	public static final String PROPERTY = "ebx.connectors.mappingPreview";
	public static final String MASK = "***";

	/** Field names or labels that usually hold personal data (EN / FR / DE spellings), matched on whole words of the name. */
	private static final Pattern PERSONAL = Pattern.compile(
		"(?i)(^|[^a-z])(e?-?mail|courriel|phone|mobile|portable|cell|tel|telephone|t[eé]l[eé]phone|fax"
			+ "|first.?name|last.?name|given.?name|family.?name|sur.?name|full.?name|maiden|pr[eé]nom|nom.?de.?famille|vorname|nachname"
			+ "|birth|dob|naissance|geburt|age|gender|sex|genre|nationality|nationalit[eé]"
			+ "|addresse?|adresse?|street|rue|strasse|zip|postal|post.?code|code.?postal|city.?of.?birth"
			+ "|iban|bic|swift|account.?number|card|credit|ssn|social.?security|insee|nir|passport|passeport|national.?id|id.?card"
			+ "|tax.?id|vat.?number|siret|salary|salaire|income|health|sant[eé]|religion|ethnic|ip.?address|geo|latitude|longitude|gps"
			+ "|person|personne|contact|employee|salari[eé]|customer.?name|client.?name)s?([^a-z]|$)");
	private static final Pattern EMAIL = Pattern.compile("^([^@\\s])[^@\\s]*@[^@\\s]+\\.([A-Za-z]{2,})$");

	private final ColumnMeaning meaning;
	private final Repository repository;
	private Adaptation catalog;
	private boolean catalogLooked;

	public PreviewPrivacy(final Repository pRepository)
	{
		this.repository = pRepository;
		this.meaning = new ColumnMeaning(pRepository);
	}

	public static Mode mode()
	{
		return PreviewPrivacy.mode(System.getProperty(PreviewPrivacy.PROPERTY));
	}

	/** Pure form of {@link #mode()}: absent, empty or not one of the three words means {@code OFF} (closed by default). */
	static Mode mode(final String pValue)
	{
		final String value = pValue == null ? "" : pValue.trim().toUpperCase(Locale.ENGLISH);
		try
		{
			return Mode.valueOf(value);
		}
		catch (final IllegalArgumentException ex)
		{
			return Mode.OFF; // absent or unknown value: closed
		}
	}

	/** {@code -Debx.connectors.mappingPreview.nameRules=true} also masks columns whose name looks personal when the catalog does not know them (default false). */
	public static boolean nameRules()
	{
		return "true".equalsIgnoreCase(System.getProperty(PreviewPrivacy.PROPERTY + ".nameRules", "false").trim());
	}

	/** The catalog name of an EBX table, as the catalog scan writes it: {@code <dataspace>/<dataset><tablePath>}. */
	public static String ebxTable(final String pDataspace, final String pDataset, final String pTablePath)
	{
		return OpenLineageEmitter.ebxName(pDataset, pTablePath, pDataspace);
	}

	/**
	 * Never throws: an error while classifying masks the column.
	 *
	 * @param pLocale a locale of the instance (the session's), used for the field label the name rules read
	 */
	public Decision classify(final String pEbxTable, final SchemaNode pNode, final Locale pLocale)
	{
		try
		{
			final String sourcePath = "./" + pNode.getPathInAdaptation().format().replaceFirst("^/+", "");
			final Adaptation column = this.meaning.catalogColumn(pEbxTable, sourcePath);
			if (column != null)
			{
				return this.byCatalog(column);
			}
			if (!PreviewPrivacy.nameRules())
			{
				return new Decision(false, null); // not classified in the catalog: shown
			}
			final String name = pNode.getPathInAdaptation().getLastStep().format();
			// a locale of the instance: Locale.ENGLISH is not one where the locales are en-US and fr-FR
			final String label = pNode.getLabel(pLocale == null ? Locale.getDefault() : pLocale);
			if (PreviewPrivacy.looksPersonal(name) || PreviewPrivacy.looksPersonal(label))
			{
				return new Decision(true, "name");
			}
			return new Decision(false, null);
		}
		catch (final RuntimeException ex)
		{
			return new Decision(true, "error"); // the classification could not be read: not shown
		}
	}

	private Decision byCatalog(final Adaptation pColumn)
	{
		final String sensitivity = pColumn.getString(Path.parse("./sensitivity"));
		// a column the steward has not classified (empty sensitivity) is shown; any other level than PUBLIC / INTERNAL masks it
		if (sensitivity != null && !sensitivity.trim().isEmpty() && !CatalogPreview.visibleClassification(sensitivity.trim().toUpperCase(Locale.ENGLISH)))
		{
			return new Decision(true, "catalog");
		}
		final Object tags = pColumn.get(Path.parse("./tags"));
		if (tags instanceof List && !((List<?>) tags).isEmpty())
		{
			final Adaptation catalogDataset = this.catalog();
			final AdaptationTable tagTable = catalogDataset == null ? null : catalogDataset.getTable(Path.parse("/root/Tag"));
			if (tagTable == null)
			{
				return new Decision(true, "error"); // the column carries tags that cannot be read: not shown
			}
			for (final Object code : (List<?>) tags)
			{
				final Adaptation tag = code instanceof String ? tagTable.lookupAdaptationByPrimaryKey(PrimaryKey.parseString((String) code)) : null;
				if ("PERSONAL_DATA".equals(code) || tag != null && PreviewPrivacy.marked(tag.getString(Path.parse("./sensitivity")), tag.getString(Path.parse("./family"))))
				{
					return new Decision(true, "catalog");
				}
			}
		}
		return new Decision(false, null);
	}

	/** A tag masks only when it is explicitly personal data, or classified above INTERNAL (an empty classification does not). */
	static boolean marked(final String pSensitivity, final String pFamily)
	{
		if ("PERSONAL_DATA".equals(pFamily))
		{
			return true;
		}
		return pSensitivity != null && !pSensitivity.trim().isEmpty() && !CatalogPreview.visibleClassification(pSensitivity.trim().toUpperCase(Locale.ENGLISH));
	}

	private Adaptation catalog()
	{
		if (!this.catalogLooked)
		{
			this.catalogLooked = true;
			try
			{
				this.catalog = CatalogDetection.local(this.repository).adaptation;
			}
			catch (final RuntimeException ex)
			{
				this.catalog = null;
			}
		}
		return this.catalog;
	}

	static boolean looksPersonal(final String pName)
	{
		if (pName == null || pName.trim().isEmpty())
		{
			return false;
		}
		// camelCase and snake_case become separate words: firstName -> first Name
		final String words = pName.replaceAll("([a-z])([A-Z])", "$1 $2").replace('_', ' ').replace('-', ' ');
		return PreviewPrivacy.PERSONAL.matcher(words).find();
	}

	/** The masked form of a value: an e-mail keeps its first letter and top-level domain (j***@***.com), anything else is ***. */
	public static String mask(final String pValue)
	{
		if (pValue == null)
		{
			return null;
		}
		final java.util.regex.Matcher m = PreviewPrivacy.EMAIL.matcher(pValue.trim());
		if (m.matches())
		{
			return m.group(1) + "***@***." + m.group(2);
		}
		return PreviewPrivacy.MASK;
	}

	/** Audit line written each time sample data is displayed (who, which table, how many rows and masked columns). */
	public static void audit(final Session pSession, final String pEbxTable, final String pMappingId, final int pRows, final int pMasked, final Mode pMode)
	{
		final String user = pSession == null || pSession.getUserReference() == null ? "?" : pSession.getUserReference().getUserId();
		ConnectorService.log().info("[connectors][privacy] sample data displayed: user=" + user + " table=" + pEbxTable + " mapping=" + pMappingId
			+ " rows=" + pRows + " maskedColumns=" + pMasked + " mode=" + pMode);
	}
}
