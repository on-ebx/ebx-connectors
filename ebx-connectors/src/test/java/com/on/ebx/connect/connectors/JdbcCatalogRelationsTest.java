package com.on.ebx.connect.connectors;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.on.ebx.connect.spi.ConnectorConfig;

/**
 * The catalog scan of a database reads the foreign keys the database declares ({@code DatabaseMetaData.getImportedKeys}) and writes
 * them on the columns as {@code referencedTable} (the qualified name of the table pointed to, spelled as the scan spells a table) and
 * {@code referencedColumn}. A column without foreign key carries both as null, so that a key dropped at the source is dropped in
 * the catalog; a view carries neither. Runs on a real in-memory H2.
 */
public final class JdbcCatalogRelationsTest
{
	private static final String URL = "jdbc:h2:mem:catalogrelations;DB_CLOSE_DELAY=-1";

	private JdbcCatalogRelationsTest() { }

	public static void main(final String[] pArgs) throws Exception
	{
		try (Connection setup = DriverManager.getConnection(URL); Statement statement = setup.createStatement())
		{
			statement.execute("CREATE SCHEMA REF");
			statement.execute("CREATE SCHEMA SALES");
			statement.execute("CREATE TABLE REF.COUNTRY (ISO2 CHAR(2) PRIMARY KEY, NAME VARCHAR(80))");
			statement.execute("CREATE TABLE SALES.CUSTOMER (CUSTOMER_ID INT PRIMARY KEY, NAME VARCHAR(80), COUNTRY CHAR(2), SPONSOR INT,"
				+ " CONSTRAINT FK_CUSTOMER_COUNTRY FOREIGN KEY (COUNTRY) REFERENCES REF.COUNTRY (ISO2),"
				+ " CONSTRAINT FK_CUSTOMER_SPONSOR FOREIGN KEY (SPONSOR) REFERENCES SALES.CUSTOMER (CUSTOMER_ID))");
			statement.execute("CREATE TABLE SALES.ORDERS (ORDER_ID BIGINT PRIMARY KEY, BUYER INT NOT NULL, STATUS VARCHAR(20),"
				+ " CONSTRAINT FK_ORDERS_CUSTOMER FOREIGN KEY (BUYER) REFERENCES SALES.CUSTOMER (CUSTOMER_ID))");
			statement.execute("CREATE TABLE SALES.ORDER_LINE (ORDER_ID BIGINT, LINE_NO INT, QUANTITY INT, PRIMARY KEY (ORDER_ID, LINE_NO),"
				+ " CONSTRAINT FK_LINE_ORDER FOREIGN KEY (ORDER_ID) REFERENCES SALES.ORDERS (ORDER_ID))");
			statement.execute("CREATE TABLE SALES.SHIPMENT (SHIPMENT_ID INT PRIMARY KEY, ORDER_ID BIGINT, LINE_NO INT,"
				+ " CONSTRAINT FK_SHIPMENT_LINE FOREIGN KEY (ORDER_ID, LINE_NO) REFERENCES SALES.ORDER_LINE (ORDER_ID, LINE_NO))");
			statement.execute("CREATE VIEW SALES.OPEN_ORDERS AS SELECT ORDER_ID, BUYER FROM SALES.ORDERS WHERE STATUS = 'OPEN'");
		}
		final JdbcConnector connector = new JdbcConnector();
		final ConnectorConfig config = new ConnectorConfig();
		config.setId("REL");
		config.setBaseUrl(URL);
		connector.configure(config);
		final Map<String, String> inputs = new LinkedHashMap<String, String>();
		inputs.put("source", "DEMO");
		inputs.put("schemas", "SALES,REF");
		final JsonNode scan = connector.execute(null, "catalog", inputs, null);
		final Map<String, JsonNode> columns = new HashMap<String, JsonNode>();
		for (final JsonNode table : scan.path("tables"))
		{
			for (final JsonNode column : table.path("columns"))
			{
				columns.put(table.path("qualifiedName").asText() + "." + column.path("name").asText(), column);
			}
		}
		check(columns.size() >= 16, "the columns of the six objects: " + columns.keySet());

		expect(columns.get("SALES.ORDERS.BUYER"), "SALES.CUSTOMER", "CUSTOMER_ID", "a foreign key whose column is not named like the key it points to");
		expect(columns.get("SALES.CUSTOMER.COUNTRY"), "REF.COUNTRY", "ISO2", "a foreign key to a table of another schema");
		expect(columns.get("SALES.CUSTOMER.SPONSOR"), "SALES.CUSTOMER", "CUSTOMER_ID", "a table that points to itself");
		expect(columns.get("SALES.ORDER_LINE.ORDER_ID"), "SALES.ORDERS", "ORDER_ID", "a column of a composite key that is also a foreign key");
		expect(columns.get("SALES.SHIPMENT.ORDER_ID"), "SALES.ORDER_LINE", "ORDER_ID", "the first column of a two-column foreign key");
		expect(columns.get("SALES.SHIPMENT.LINE_NO"), "SALES.ORDER_LINE", "LINE_NO", "its second column, to its own target column");

		for (final String plain : new String[] { "SALES.ORDERS.STATUS", "SALES.ORDERS.ORDER_ID", "SALES.CUSTOMER.NAME", "REF.COUNTRY.ISO2", "SALES.ORDER_LINE.LINE_NO" })
		{
			final JsonNode column = columns.get(plain);
			check(column.has("referencedTable") && column.get("referencedTable").isNull() && column.has("referencedColumn") && column.get("referencedColumn").isNull(),
				plain + " has no foreign key and says so (null, not absent): a key dropped at the source is dropped in the catalog: " + column);
		}
		final JsonNode viewColumn = columns.get("SALES.OPEN_ORDERS.BUYER");
		check(viewColumn != null && !viewColumn.has("referencedTable") && !viewColumn.has("referencedColumn"), "a view has no foreign key to report: " + viewColumn);
		check(columns.get("SALES.ORDERS.ORDER_ID").path("primaryKey").asBoolean() && !columns.get("SALES.ORDERS.BUYER").path("primaryKey").asBoolean(), "primary keys as before");
		System.out.println("PASS: JDBC catalog scan reads declared foreign keys (other schema, self, composite, none = null, view = absent) on a real H2");
	}

	private static void expect(final JsonNode pColumn, final String pTable, final String pTargetColumn, final String pWhy)
	{
		check(pColumn != null && pTable.equals(pColumn.path("referencedTable").asText(null)) && pTargetColumn.equals(pColumn.path("referencedColumn").asText(null)), pWhy + ": " + pColumn);
	}

	private static void check(final boolean pOk, final String pWhy)
	{
		if (!pOk)
		{
			throw new AssertionError(pWhy);
		}
	}
}
