package com.on.ebx.connect.ebx;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import com.on.ebx.connect.core.ConnectorsPaths;
import com.on.ebx.connect.ebx.ui.Messages;
import com.onwbp.adaptation.Adaptation;
import com.onwbp.adaptation.AdaptationTable;
import com.onwbp.adaptation.RequestResult;
import com.orchestranetworks.instance.ValueContext;
import com.orchestranetworks.instance.ValueContextForValidation;
import com.orchestranetworks.schema.ConstraintContext;
import com.orchestranetworks.schema.ConstraintEnumeration;
import com.orchestranetworks.schema.InvalidSchemaException;

/**
 * Value list of the setting {@code /root/Settings/defaultLlmConnector}: the connections of type {@code llm} of the
 * dataset. The value stored is the connection id, as before.
 * <p>
 * The setting used to be a foreign key to {@code /root/Connector} with the declarative filter {@code ./type = 'llm'}.
 * On a field that sits in the dataset and not in a table, EBX then reported the filter's message each time a
 * connection of another type was written, whether the setting was empty or named a valid language-model connection:
 * an error in the validation report of a dataset whose data was right. A value list computed here keeps the choice
 * limited to the language-model connections and checks the value that is actually stored.
 */
public final class DefaultLlmConnectorEnumeration implements ConstraintEnumeration<String>
{
	static final String LLM_TYPE = "llm";

	@Override
	public void setup(final ConstraintContext pContext)
	{
		// a connection deleted, or whose type changed, must show on the setting that names it
		pContext.addDependencyToInsertDeleteAndModify(ConnectorsPaths.CONNECTOR);
	}

	@Override
	public List<String> getValues(final ValueContext pContext) throws InvalidSchemaException
	{
		final List<String> ids = new ArrayList<String>();
		final AdaptationTable table = DefaultLlmConnectorEnumeration.connections(pContext);
		if (table == null)
		{
			return ids;
		}
		final RequestResult result = table.createRequestResult("./type='" + DefaultLlmConnectorEnumeration.LLM_TYPE + "'");
		try
		{
			for (Adaptation row = result.nextAdaptation(); row != null; row = result.nextAdaptation())
			{
				final String id = row.getString(ConnectorsPaths.Connector.ID);
				if (id != null)
				{
					ids.add(id);
				}
			}
		}
		finally
		{
			result.close();
		}
		Collections.sort(ids, String.CASE_INSENSITIVE_ORDER);
		return ids;
	}

	@Override
	public String displayOccurrence(final String pValue, final ValueContext pContext, final Locale pLocale) throws InvalidSchemaException
	{
		try
		{
			final Adaptation row = DefaultLlmConnectorEnumeration.connection(pValue, pContext);
			final String label = row == null ? null : row.getString(ConnectorsPaths.Connector.LABEL);
			return label == null || label.trim().isEmpty() || label.trim().equals(pValue) ? pValue : label.trim() + " (" + pValue + ")";
		}
		catch (final RuntimeException ex)
		{
			return pValue;
		}
	}

	@Override
	public void checkOccurrence(final String pValue, final ValueContextForValidation pContext) throws InvalidSchemaException
	{
		if (pValue == null || pValue.trim().isEmpty())
		{
			return;
		}
		final Adaptation row = DefaultLlmConnectorEnumeration.connection(pValue, pContext);
		if (row == null)
		{
			pContext.addMessage(Messages.getError(Messages.class, "settings.defaultLlm.unknown", pValue));
		}
		else if (!DefaultLlmConnectorEnumeration.LLM_TYPE.equals(row.getString(ConnectorsPaths.Connector.TYPE)))
		{
			pContext.addMessage(Messages.getError(Messages.class, "settings.defaultLlm.notLlm", pValue));
		}
	}

	@Override
	public String toUserDocumentation(final Locale pLocale, final ValueContext pContext) throws InvalidSchemaException
	{
		return Messages.get(Messages.class, pLocale, "settings.defaultLlm.doc");
	}

	private static AdaptationTable connections(final ValueContext pContext)
	{
		final Adaptation dataset = pContext == null ? null : pContext.getAdaptationInstance();
		return dataset == null ? null : dataset.getTable(ConnectorsPaths.CONNECTOR);
	}

	private static Adaptation connection(final String pId, final ValueContext pContext)
	{
		final AdaptationTable table = DefaultLlmConnectorEnumeration.connections(pContext);
		return table == null || pId == null ? null : table.lookupAdaptationByPrimaryKey(table.computePrimaryKey(new Object[] { pId }));
	}
}
