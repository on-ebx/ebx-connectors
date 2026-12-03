package com.on.ebx.connect.ebx.promotion;

import java.lang.management.ManagementFactory;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.management.MBeanServer;
import javax.management.ObjectName;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.on.ebx.connect.core.Json;
import com.orchestranetworks.service.Session;

/**
 * The client side of the promotion contract: finds the providers registered in this JVM (every accelerator module that offers its
 * configuration, Connectors included) and calls them with the person's session. Never reads another module's tables.
 */
public final class PromotionHub
{
	private final Session session;
	private final MBeanServer server = ManagementFactory.getPlatformMBeanServer();

	public PromotionHub(final Session pSession)
	{
		this.session = pSession;
	}

	/** Module name → provider, in the order sections are imported (PromotionEnvelope.ORDER, then by name). */
	public Map<String, ObjectName> providers()
	{
		final Map<String, ObjectName> found = new LinkedHashMap<String, ObjectName>();
		try
		{
			for (final ObjectName name : this.server.queryNames(new ObjectName(ConnectorsPromotionProvider.OBJECT_NAME_PREFIX + "*"), null))
			{
				final String module = name.getKeyProperty("module");
				if (module != null)
				{
					found.put(module, name);
				}
			}
		}
		catch (final Exception ex)
		{
			// no provider: the screens say so
		}
		final Map<String, ObjectName> ordered = new LinkedHashMap<String, ObjectName>();
		for (final String module : PromotionEnvelope.order(found.keySet()))
		{
			ordered.put(module, found.get(module));
		}
		return ordered;
	}

	/**
	 * One call; the answer's {@code result}, or an object {@code {"error": {type, message}}} when the provider refused or could not be
	 * reached (never throws).
	 */
	public JsonNode call(final ObjectName pProvider, final String pMethod, final JsonNode pParams)
	{
		final ObjectNode request = Json.object();
		request.put("method", pMethod);
		request.set("params", pParams == null ? Json.object() : pParams);
		try
		{
			final Object answer = this.server.invoke(pProvider, "handle", new Object[] { this.session, Json.write(request) },
				new String[] { Object.class.getName(), String.class.getName() });
			final JsonNode parsed = Json.parse(String.valueOf(answer));
			if (parsed != null && parsed.has("result"))
			{
				return parsed.get("result");
			}
			return parsed != null && parsed.has("error") ? parsed : PromotionHub.failure(PromotionErrors.INTERNAL, "the provider answered neither a result nor an error");
		}
		catch (final Exception ex)
		{
			return PromotionHub.failure(PromotionErrors.UNAVAILABLE, "the module could not be called: " + com.on.ebx.connect.core.Redaction.failure(ex));
		}
	}

	public static boolean isError(final JsonNode pAnswer)
	{
		return pAnswer != null && pAnswer.has("error") && pAnswer.get("error").isObject();
	}

	public static String errorMessage(final JsonNode pAnswer)
	{
		return pAnswer.path("error").path("message").asText(pAnswer.path("error").path("type").asText("error"));
	}

	private static ObjectNode failure(final String pType, final String pMessage)
	{
		final ObjectNode out = Json.object();
		final ObjectNode error = out.putObject("error");
		error.put("type", pType);
		error.put("message", pMessage);
		return out;
	}
}
