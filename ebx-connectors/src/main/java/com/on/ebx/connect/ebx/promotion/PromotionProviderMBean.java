package com.on.ebx.connect.ebx.promotion;

/**
 * The management interface of a promotion provider (contract {@code ebx-promotion.provider}, docs/PROMOTION.md): JDK types only,
 * so the module that hosts the promotion screens calls the providers of other web applications by reflection, through the platform
 * MBean server, without sharing a class.
 */
public interface PromotionProviderMBean
{
	/** The module name, as in the ObjectName {@code com.on.ebx.promotion:type=Provider,module=<name>}. */
	String getModule();

	/** The version of the contract this provider answers, {@code MAJOR.MINOR.PATCH}. */
	String getContractVersion();

	/**
	 * One request {@code {"method", "params"}}, run with the caller's rights.
	 *
	 * @param pSession the caller's {@code com.orchestranetworks.service.Session}
	 * @param pRequest JSON text
	 * @return JSON text: {@code {"result": …}} or {@code {"error": {"type", "message"}}}; never throws
	 */
	String handle(Object pSession, String pRequest);
}
