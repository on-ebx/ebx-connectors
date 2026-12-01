package com.on.ebx.connect.ebx.ui;

/**
 * What the Mapping form preview prints for a value its field could not format: the value's own text when it has one,
 * a placeholder otherwise. A file of the Digital Asset Manager printed with toString read "...MediaType@1a2b3c" in the
 * first column of the Companies table (seen on an instance, 2026-11-24).
 */
public final class MappingPreviewPlainTest
{
	public static void main(final String[] pArgs)
	{
		check("Acme".equals(MappingPreview.plain("Acme")), "a text keeps its text");
		check("42".equals(MappingPreview.plain(Integer.valueOf(42))), "a number keeps its text");
		check("12.50".equals(MappingPreview.plain(new java.math.BigDecimal("12.50"))), "a decimal keeps its text");
		check("true".equals(MappingPreview.plain(Boolean.TRUE)), "a boolean keeps its text");
		final Object opaque = new Object();
		check(MappingPreview.UNREADABLE.equals(MappingPreview.plain(opaque)), "an object without text is a placeholder");
		check(!MappingPreview.plain(opaque).contains("@"), "never a class name and an address");
		check(MappingPreview.UNREADABLE.equals(MappingPreview.plain(new java.util.ArrayList<String>())), "a collection that reached here is a placeholder");
		System.out.println("PASS: Mapping form preview prints no object address for a value without text");
	}

	private static void check(final boolean pCondition, final String pMessage)
	{
		if (!pCondition)
		{
			throw new AssertionError(pMessage);
		}
	}
}
