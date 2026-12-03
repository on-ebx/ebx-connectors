package com.on.ebx.connect.ebx.ui;

import com.on.ebx.connect.core.ConnectorsPaths;
import com.orchestranetworks.service.ServiceKey;
import com.orchestranetworks.ui.selection.RecordEntitySelection;
import com.orchestranetworks.userservice.UserService;
import com.orchestranetworks.userservice.declaration.ActivationContextOnRecord;
import com.orchestranetworks.userservice.declaration.UserServiceDeclaration;
import com.orchestranetworks.userservice.declaration.UserServicePropertiesDefinitionContext;
import com.orchestranetworks.userservice.declaration.WebComponentDeclarationContext;

/** "Export for another environment", on one connection or one mapping (its flow). */
public final class ConfigExportOnRecordDeclaration implements UserServiceDeclaration.OnRecord
{
	public static final String SERVICE_NAME = "ConfigExportRecord";
	private final ServiceKey serviceKey;

	public ConfigExportOnRecordDeclaration(final String pModuleName)
	{
		this.serviceKey = ServiceKey.forModuleServiceName(pModuleName, ConfigExportOnRecordDeclaration.SERVICE_NAME);
	}

	@Override
	public UserService<RecordEntitySelection> createUserService()
	{
		return new ConfigExportUserService<RecordEntitySelection>();
	}

	@Override
	public void declareWebComponent(final WebComponentDeclarationContext pContext)
	{
		pContext.setAvailableAsToolbarAction(true);
	}

	@Override
	public void defineActivation(final ActivationContextOnRecord pContext)
	{
		pContext.includeAllDatasets();
		pContext.includeSchemaNodesMatching(ConnectorsPaths.CONNECTOR, ConnectorsPaths.MAPPING);
		// the document shows every setting of a connection but its secrets: the same right as the REST export
		pContext.setPermissionRule(com.on.ebx.connect.ebx.ConnectorsAccess.rule(com.on.ebx.connect.ebx.ConnectorsAccess.Right.MANAGE));
	}

	@Override
	public void defineProperties(final UserServicePropertiesDefinitionContext pContext)
	{
		pContext.setGroup(com.on.ebx.connect.ebx.ConnectorsModuleRegistration.SERVICE_GROUP);
		pContext.setLabel(Messages.getInfo(ConfigExportOnRecordDeclaration.class, "configExport.label.record"));
		pContext.setDescription(Messages.getInfo(ConfigExportOnRecordDeclaration.class, "configExport.description"));
	}

	@Override
	public ServiceKey getServiceKey()
	{
		return this.serviceKey;
	}
}
