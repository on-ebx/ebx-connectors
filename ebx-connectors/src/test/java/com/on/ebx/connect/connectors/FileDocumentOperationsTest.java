package com.on.ebx.connect.connectors;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.on.ebx.connect.core.Json;
import com.on.ebx.connect.spi.ConnectorConfig;
import com.on.ebx.connect.spi.ConnectorException;
import com.on.ebx.connect.spi.Operation;

/**
 * The {@code put} / {@code get} / {@code move} operations of the file connectors, on an in-memory store: a ready-made
 * document is written byte for byte (never re-serialised), create refuses an existing file, a store that can rename
 * writes a temporary file first, and {@code get} gives text or base64.
 */
public final class FileDocumentOperationsTest
{
	private FileDocumentOperationsTest() { }

	public static void main(final String[] pArgs) throws Exception
	{
		final String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<a b=\"é\">x &amp; y</a>\n";

		// A store that can rename: temporary file, then rename; nothing named .part is left.
		final Store renaming = new Store(true);
		renaming.configure(FileDocumentOperationsTest.config("pool"));
		final JsonNode put = renaming.execute(null, "put", FileDocumentOperationsTest.inputs("path", "to-pool/CIN-1.xml"), FileDocumentOperationsTest.text(xml));
		check("pool/to-pool/CIN-1.xml".equals(put.path("path").asText()), "put answers the full path");
		check(put.path("bytes").asInt() == xml.getBytes(StandardCharsets.UTF_8).length, "put answers the byte count");
		check(put.path("sha256").asText().length() == 64, "put answers a SHA-256");
		check(new String(renaming.files.get("pool/to-pool/CIN-1.xml"), StandardCharsets.UTF_8).equals(xml), "the document is written as it is");
		check(renaming.writes.size() == 1 && renaming.writes.get(0).equals("pool/to-pool/.CIN-1.xml.part"), "a renaming store writes a temporary file first");
		for (final String name : renaming.files.keySet()) check(!name.endsWith(".part"), "no temporary file is left");

		// create refuses an existing file; overwrite replaces it.
		try
		{
			renaming.execute(null, "put", FileDocumentOperationsTest.inputs("path", "to-pool/CIN-1.xml"), FileDocumentOperationsTest.text("other"));
			throw new AssertionError("create must refuse an existing file");
		}
		catch (final ConnectorException ex)
		{
			check(ex.getMessage().contains("already exists"), "the refusal says why: " + ex.getMessage());
		}
		final Map<String, String> overwrite = FileDocumentOperationsTest.inputs("path", "to-pool/CIN-1.xml");
		overwrite.put("mode", "overwrite");
		check("overwrite".equals(renaming.execute(null, "put", overwrite, FileDocumentOperationsTest.text("other")).path("mode").asText()), "overwrite replaces");
		check("other".equals(new String(renaming.files.get("pool/to-pool/CIN-1.xml"), StandardCharsets.UTF_8)), "the file holds the new document");

		// get: text when UTF-8, base64 otherwise or on request; null when absent.
		renaming.files.put("pool/from-pool/CIC-1.xml", xml.getBytes(StandardCharsets.UTF_8));
		final JsonNode got = renaming.execute(null, "get", FileDocumentOperationsTest.inputs("path", "from-pool/CIC-1.xml"), null);
		check(xml.equals(got.path("content").asText()) && "CIC-1.xml".equals(got.path("name").asText()), "get gives the text and the name");
		renaming.files.put("pool/bin.dat", new byte[] { (byte) 0xff, 0x00, (byte) 0xfe });
		final JsonNode binary = renaming.execute(null, "get", FileDocumentOperationsTest.inputs("path", "bin.dat"), null);
		check(!binary.has("content") && "/wD+".equals(binary.path("contentBase64").asText()), "bytes that are not UTF-8 come as base64");
		final Map<String, String> asBase64 = FileDocumentOperationsTest.inputs("path", "from-pool/CIC-1.xml");
		asBase64.put("encoding", "base64");
		check(renaming.execute(null, "get", asBase64, null).has("contentBase64"), "encoding=base64 is honoured");
		check(renaming.execute(null, "get", FileDocumentOperationsTest.inputs("path", "nothing.xml"), null) == null, "a missing file gives null");

		// base64 document, written byte for byte.
		final ObjectNode b64 = Json.object();
		b64.put("contentBase64", "/wD+");
		renaming.execute(null, "put", FileDocumentOperationsTest.inputs("path", "raw.bin"), b64);
		check(renaming.files.get("pool/raw.bin").length == 3 && renaming.files.get("pool/raw.bin")[0] == (byte) 0xff, "a base64 document is decoded");

		// move: under the root only, refuses an existing target.
		final Map<String, String> move = FileDocumentOperationsTest.inputs("path", "from-pool/CIC-1.xml");
		move.put("to", "from-pool/done/CIC-1.xml");
		check("pool/from-pool/done/CIC-1.xml".equals(renaming.execute(null, "move", move, null).path("path").asText()), "move answers the new path");
		check(!renaming.files.containsKey("pool/from-pool/CIC-1.xml") && renaming.files.containsKey("pool/from-pool/done/CIC-1.xml"), "the file moved");
		final Map<String, String> outside = FileDocumentOperationsTest.inputs("path", "from-pool/done/CIC-1.xml");
		outside.put("to", "../escape.xml");
		FileDocumentOperationsTest.refused(renaming, "move", outside, null, "Parent traversal");

		// Bad documents are refused before anything is written.
		final int before = renaming.writes.size();
		FileDocumentOperationsTest.refused(renaming, "put", FileDocumentOperationsTest.inputs("path", "x.xml"), Json.object(), "exactly one of");
		final ObjectNode both = FileDocumentOperationsTest.text("a");
		both.put("contentBase64", "YQ==");
		FileDocumentOperationsTest.refused(renaming, "put", FileDocumentOperationsTest.inputs("path", "x.xml"), both, "exactly one of");
		final ObjectNode notBase64 = Json.object();
		notBase64.put("contentBase64", "!!!");
		FileDocumentOperationsTest.refused(renaming, "put", FileDocumentOperationsTest.inputs("path", "x.xml"), notBase64, "not valid base64");
		final Map<String, String> badMode = FileDocumentOperationsTest.inputs("path", "x.xml");
		badMode.put("mode", "append");
		FileDocumentOperationsTest.refused(renaming, "put", badMode, FileDocumentOperationsTest.text("a"), "mode must be");
		final Map<String, String> tooBig = FileDocumentOperationsTest.inputs("path", "x.xml");
		tooBig.put("max.bytes", "2");
		FileDocumentOperationsTest.refused(renaming, "put", tooBig, FileDocumentOperationsTest.text("abc"), "max.bytes");
		check(renaming.writes.size() == before, "a refused document writes nothing");

		// A store that cannot rename writes the file directly, and refuses move.
		final Store plain = new Store(false);
		plain.configure(FileDocumentOperationsTest.config(""));
		plain.execute(null, "put", FileDocumentOperationsTest.inputs("path", "a/CIN.xml"), FileDocumentOperationsTest.text(xml));
		check(plain.writes.size() == 1 && plain.writes.get(0).equals("a/CIN.xml"), "a store that cannot rename writes the file itself");
		final Map<String, String> plainMove = FileDocumentOperationsTest.inputs("path", "a/CIN.xml");
		plainMove.put("to", "a/done/CIN.xml");
		FileDocumentOperationsTest.refused(plain, "move", plainMove, null, "cannot move");

		// A connector that does not list an operation does not run it.
		final Store limited = new Store(true)
		{
			@Override
			public List<Operation> getOperations()
			{
				return java.util.Collections.singletonList(Operation.search("read", "read", "path"));
			}
		};
		limited.configure(FileDocumentOperationsTest.config(""));
		FileDocumentOperationsTest.refused(limited, "put", FileDocumentOperationsTest.inputs("path", "x.xml"), FileDocumentOperationsTest.text("a"), "unknown operation");
		check(limited.writes.isEmpty(), "an operation the connector does not list writes nothing");

		// The three operations are listed with the right kind.
		int seen = 0;
		for (final Operation operation : new Store(true).getOperations())
		{
			if ("put".equals(operation.getName()) || "move".equals(operation.getName())) { check(operation.getKind() == Operation.Kind.WRITE, operation.getName() + " is a write"); seen++; }
			if ("get".equals(operation.getName())) { check(operation.getKind() == Operation.Kind.SEARCH, "get is a search"); seen++; }
		}
		check(seen == 3, "put, get and move are listed");
		// SFTP privateKey: the key itself (through a reference) or a path
		check(SftpConnector.isKeyContent("-----BEGIN OPENSSH PRIVATE KEY-----\nb3Bl\n-----END OPENSSH PRIVATE KEY-----"), "an OpenSSH key is key content");
		check(SftpConnector.isKeyContent("-----BEGIN RSA PRIVATE KEY-----\nMIIE\n-----END RSA PRIVATE KEY-----"), "a PEM key is key content");
		check(!SftpConnector.isKeyContent("/home/ebx/.ssh/id_ed25519") && !SftpConnector.isKeyContent(null), "a path is not key content");
		System.out.println("FileDocumentOperationsTest: all checks passed");
	}

	private static void refused(final Store pStore, final String pOperation, final Map<String, String> pInputs, final JsonNode pPayload, final String pExpected) throws Exception
	{
		try
		{
			pStore.execute(null, pOperation, pInputs, pPayload);
		}
		catch (final ConnectorException | IllegalArgumentException ex)
		{
			check(ex.getMessage().contains(pExpected), pOperation + " refusal must say '" + pExpected + "': " + ex.getMessage());
			return;
		}
		throw new AssertionError(pOperation + " should have been refused (" + pExpected + ")");
	}

	private static ConnectorConfig config(final String pRoot)
	{
		final ConnectorConfig config = new ConnectorConfig();
		if (!pRoot.isEmpty()) config.setProperty("root", pRoot);
		return config;
	}

	private static ObjectNode text(final String pText)
	{
		final ObjectNode document = Json.object();
		document.put("content", pText);
		return document;
	}

	private static Map<String, String> inputs(final String pName, final String pValue)
	{
		final Map<String, String> inputs = new LinkedHashMap<String, String>();
		inputs.put(pName, pValue);
		return inputs;
	}

	private static void check(final boolean pCondition, final String pMessage)
	{
		if (!pCondition) throw new AssertionError(pMessage);
	}

	private static class Store extends AbstractFileConnector
	{
		final Map<String, byte[]> files = new LinkedHashMap<String, byte[]>();
		final List<String> writes = new ArrayList<String>();
		private final boolean renames;

		Store(final boolean pRenames)
		{
			this.renames = pRenames;
		}

		public String getType() { return "memory"; }
		public String getLabel() { return "Memory"; }
		protected byte[] readBytes(final String pPath) { return this.files.get(pPath); }
		protected void writeBytes(final String pPath, final byte[] pContent, final String pContentType) { this.writes.add(pPath); this.files.put(pPath, pContent); }
		protected List<Entry> listEntries(final String pPrefix, final int pMax) { return new ArrayList<Entry>(); }
		protected boolean canMove() { return this.renames; }
		protected void deleteFile(final String pPath) { this.files.remove(pPath); }
		protected void moveFile(final String pFrom, final String pTo) throws ConnectorException
		{
			if (this.files.containsKey(pTo)) throw new ConnectorException("target exists");
			this.files.put(pTo, this.files.remove(pFrom));
		}
	}
}
