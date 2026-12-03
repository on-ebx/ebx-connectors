package com.on.ebx.connect.ebx.promotion;

import java.lang.management.ManagementFactory;

import javax.management.MBeanServer;
import javax.management.ObjectName;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.on.ebx.connect.core.Json;
import com.orchestranetworks.instance.Repository;
import com.orchestranetworks.service.Session;

/**
 * The promotion provider of ebx-connectors: connections and flows (docs/PROMOTION.md). Registered at repository startup, unregistered
 * when the module stops; {@code -Debx.connectors.promotion=false} leaves it unregistered.
 */
public final class ConnectorsPromotionProvider implements PromotionProviderMBean
{
	public static final String MODULE = "ebx-connectors";
	public static final String CONTRACT = "1.0.0";
	public static final String OBJECT_NAME_PREFIX = "com.on.ebx.promotion:type=Provider,module=";

	@Override
	public String getModule()
	{
		return ConnectorsPromotionProvider.MODULE;
	}

	@Override
	public String getContractVersion()
	{
		return ConnectorsPromotionProvider.CONTRACT;
	}

	@Override
	public String handle(final Object pSession, final String pRequest)
	{
		final Thread thread = Thread.currentThread();
		final ClassLoader previous = thread.getContextClassLoader();
		thread.setContextClassLoader(ConnectorsPromotionProvider.class.getClassLoader());
		try
		{
			return Json.write(ConnectorsPromotionProvider.answer(pSession, pRequest));
		}
		finally
		{
			thread.setContextClassLoader(previous);
		}
	}

	static ObjectNode answer(final Object pSession, final String pRequest)
	{
		final ObjectNode out = Json.object();
		try
		{
			if (!(pSession instanceof Session))
			{
				return PromotionErrors.error(out, PromotionErrors.INVALID_REQUEST, "a session of the caller is required");
			}
			final JsonNode request = Json.parse(pRequest);
			final String method = request == null ? null : request.path("method").asText(null);
			if (method == null)
			{
				return PromotionErrors.error(out, PromotionErrors.INVALID_REQUEST, "the request needs a method");
			}
			final ConnectorsPromotion promotion = new ConnectorsPromotion((Session) pSession, Repository.getDefault());
			out.set("result", promotion.call(method, request.path("params")));
			return out;
		}
		catch (final PromotionErrors.Failure ex)
		{
			return PromotionErrors.error(out, ex.type, ex.getMessage());
		}
		catch (final Exception ex)
		{
			return PromotionErrors.error(out, PromotionErrors.INTERNAL, com.on.ebx.connect.core.Redaction.failure(ex));
		}
	}

	/** True unless {@code -Debx.connectors.promotion=false}. */
	public static boolean enabled()
	{
		final String value = System.getProperty("ebx.connectors.promotion");
		return value == null || !"false".equalsIgnoreCase(value.trim());
	}

	public static void register()
	{
		if (!ConnectorsPromotionProvider.enabled())
		{
			return;
		}
		try
		{
			final MBeanServer server = ManagementFactory.getPlatformMBeanServer();
			final ObjectName name = new ObjectName(ConnectorsPromotionProvider.OBJECT_NAME_PREFIX + ConnectorsPromotionProvider.MODULE);
			if (server.isRegistered(name))
			{
				server.unregisterMBean(name);
			}
			// the class name does not follow the Standard MBean naming rule (ClassName + "MBean"): register it through its interface
			server.registerMBean(new javax.management.StandardMBean(new ConnectorsPromotionProvider(), PromotionProviderMBean.class), name);
		}
		catch (final Exception ex)
		{
			throw new IllegalStateException("Could not register the promotion provider of " + ConnectorsPromotionProvider.MODULE, ex);
		}
	}

	public static void unregister()
	{
		try
		{
			final MBeanServer server = ManagementFactory.getPlatformMBeanServer();
			final ObjectName name = new ObjectName(ConnectorsPromotionProvider.OBJECT_NAME_PREFIX + ConnectorsPromotionProvider.MODULE);
			if (server.isRegistered(name))
			{
				server.unregisterMBean(name);
			}
		}
		catch (final Exception ex)
		{
			// shutting down: nothing to do
		}
	}
}
