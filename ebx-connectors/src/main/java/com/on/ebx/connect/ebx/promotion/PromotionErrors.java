package com.on.ebx.connect.ebx.promotion;

import com.fasterxml.jackson.databind.node.ObjectNode;

/** The error types of the promotion contract and the exception that carries one. */
public final class PromotionErrors
{
	public static final String INVALID_REQUEST = "INVALID_REQUEST";
	public static final String FORBIDDEN = "FORBIDDEN";
	public static final String UNAVAILABLE = "UNAVAILABLE";
	public static final String INTERNAL = "INTERNAL";

	private PromotionErrors()
	{
	}

	static ObjectNode error(final ObjectNode pOut, final String pType, final String pMessage)
	{
		pOut.remove("result");
		final ObjectNode error = pOut.putObject("error");
		error.put("type", pType);
		error.put("message", pMessage == null ? pType : pMessage);
		return pOut;
	}

	/** A refusal with its contract type. */
	public static final class Failure extends Exception
	{
		private static final long serialVersionUID = 1L;
		final String type;

		public Failure(final String pType, final String pMessage)
		{
			super(pMessage);
			this.type = pType;
		}
	}
}
