package com.on.ebx.connect.core;

/**
 * The decisions of the Mapping form's sample rows that need no ON EBX: the mode read from the JVM option (closed by
 * default, like every function that arrived after the October release), what a tag masks, what a column name that looks
 * personal is, and the masked form of a value.
 */
public final class PreviewPrivacyTest
{
	public static void main(final String[] pArgs)
	{
		// closed by default: absent, empty, misspelt or any other word is OFF; only the two opening words open
		check(PreviewPrivacy.mode(null) == PreviewPrivacy.Mode.OFF, "no option: closed");
		check(PreviewPrivacy.mode("") == PreviewPrivacy.Mode.OFF, "empty option: closed");
		check(PreviewPrivacy.mode("  ") == PreviewPrivacy.Mode.OFF, "blank option: closed");
		check(PreviewPrivacy.mode("on") == PreviewPrivacy.Mode.OFF, "a word that is not one of the three: closed");
		check(PreviewPrivacy.mode("true") == PreviewPrivacy.Mode.OFF, "true is not an opening word: closed");
		check(PreviewPrivacy.mode("off") == PreviewPrivacy.Mode.OFF, "off: closed");
		check(PreviewPrivacy.mode("masked") == PreviewPrivacy.Mode.MASKED, "masked opens with masking");
		check(PreviewPrivacy.mode(" Masked ") == PreviewPrivacy.Mode.MASKED, "case and spaces are forgiven");
		check(PreviewPrivacy.mode("full") == PreviewPrivacy.Mode.FULL, "full opens without masking");

		final String before = System.getProperty(PreviewPrivacy.PROPERTY);
		final String beforeRules = System.getProperty(PreviewPrivacy.PROPERTY + ".nameRules");
		try
		{
			System.clearProperty(PreviewPrivacy.PROPERTY);
			System.clearProperty(PreviewPrivacy.PROPERTY + ".nameRules");
			check(PreviewPrivacy.mode() == PreviewPrivacy.Mode.OFF, "the JVM option absent: closed");
			check(!PreviewPrivacy.nameRules(), "name rules are off by default");
			System.setProperty(PreviewPrivacy.PROPERTY, "masked");
			System.setProperty(PreviewPrivacy.PROPERTY + ".nameRules", "TRUE");
			check(PreviewPrivacy.mode() == PreviewPrivacy.Mode.MASKED, "the JVM option is read at each call");
			check(PreviewPrivacy.nameRules(), "name rules on");
		}
		finally
		{
			restore(PreviewPrivacy.PROPERTY, before);
			restore(PreviewPrivacy.PROPERTY + ".nameRules", beforeRules);
		}

		// a tag masks when it is personal data, or classified above INTERNAL; an unclassified tag does not
		check(PreviewPrivacy.marked(null, "PERSONAL_DATA"), "a personal-data tag masks");
		check(PreviewPrivacy.marked("CONFIDENTIAL", "BUSINESS"), "a confidential tag masks");
		check(PreviewPrivacy.marked(" restricted ", null), "a restricted tag masks, whatever its case");
		check(!PreviewPrivacy.marked("INTERNAL", "BUSINESS"), "an internal tag does not mask");
		check(!PreviewPrivacy.marked("PUBLIC", null), "a public tag does not mask");
		check(!PreviewPrivacy.marked(null, "BUSINESS"), "a tag without classification does not mask");
		check(!PreviewPrivacy.marked("", null), "an empty classification does not mask");

		// names that look personal (camelCase and snake_case are split into words)
		for (final String name : new String[] { "email", "eMail", "contactEmail", "phone_number", "firstName", "last_name", "birthDate",
			"dateOfBirth", "IBAN", "postalCode", "Adresse", "prenom", "salary", "nationalId", "ipAddress" })
		{
			check(PreviewPrivacy.looksPersonal(name), name + " looks personal");
		}
		for (final String name : new String[] { "sku", "currency", "unitPrice", "status", "leadTime", "telemetry", "package", "storage", null, " " })
		{
			check(!PreviewPrivacy.looksPersonal(name), name + " does not look personal");
		}

		// the masked form never carries the value: an e-mail keeps its first letter and its top-level domain only
		check("***".equals(PreviewPrivacy.mask("Jeanne Martin")), "a value is replaced whole");
		check("j***@***.com".equals(PreviewPrivacy.mask("jeanne.martin@example.com")), "an e-mail keeps one letter and the top-level domain");
		check("***".equals(PreviewPrivacy.mask("not an e-mail @ all")), "what is not an e-mail is replaced whole");
		check(PreviewPrivacy.mask(null) == null, "no value stays no value");

		System.out.println("PASS: Mapping form sample rows (closed by default, tag and name rules, masked form of a value)");
	}

	private static void restore(final String pName, final String pValue)
	{
		if (pValue == null)
		{
			System.clearProperty(pName);
		}
		else
		{
			System.setProperty(pName, pValue);
		}
	}

	private static void check(final boolean pCondition, final String pMessage)
	{
		if (!pCondition)
		{
			throw new AssertionError(pMessage);
		}
	}
}
