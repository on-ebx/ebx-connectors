package com.on.ebx.connect.ebx.ui;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

/**
 * Every message bundle of the module is valid UTF-8. A bundle that holds one byte that is not (a line saved as
 * ISO-8859-1 by an editor) is read WHOLE as ISO-8859-1 by the JDK, and every other accented label of that language is
 * then shown garbled: the file is the unit, not the line. Reads the sources; argument or {@code ebx.connectors.moduleDir}
 * = the module folder.
 */
public final class MessageBundlesEncodingTest
{
	public static void main(final String[] pArgs) throws IOException
	{
		final String module = pArgs.length > 0 ? pArgs[0] : System.getProperty("ebx.connectors.moduleDir", ".");
		final Path resources = Paths.get(module, "src", "main", "resources");
		final List<String> broken = new ArrayList<String>();
		final int[] bundles = new int[1];
		Files.walkFileTree(resources, new SimpleFileVisitor<Path>()
		{
			@Override
			public FileVisitResult visitFile(final Path pFile, final BasicFileAttributes pAttributes) throws IOException
			{
				if (pFile.getFileName().toString().endsWith(".properties"))
				{
					bundles[0]++;
					try
					{
						StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
							.onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(Files.readAllBytes(pFile)));
					}
					catch (final CharacterCodingException ex)
					{
						broken.add(resources.relativize(pFile).toString());
					}
				}
				return FileVisitResult.CONTINUE;
			}
		});
		if (bundles[0] == 0)
		{
			throw new AssertionError("no .properties file under " + resources + ": wrong module folder");
		}
		if (!broken.isEmpty())
		{
			throw new AssertionError("not valid UTF-8 (the JDK would read the whole file as ISO-8859-1): " + broken);
		}
		System.out.println("PASS: " + bundles[0] + " message and resource bundles are valid UTF-8");
	}
}
