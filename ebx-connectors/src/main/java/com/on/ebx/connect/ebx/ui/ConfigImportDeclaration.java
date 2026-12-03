package com.on.ebx.connect.ebx.ui;

import com.on.ebx.connect.core.ConnectorsPaths;
import com.orchestranetworks.service.ServiceKey;
import com.orchestranetworks.ui.selection.TableViewEntitySelection;
import com.orchestranetworks.userservice.UserService;
import com.orchestranetworks.userservice.declaration.ActivationContextOnTableView;
import com.orchestranetworks.userservice.declaration.UserServiceDeclaration;
import com.orchestranetworks.userservice.declaration.UserServicePropertiesDefinitionContext;
import com.orchestranetworks.userservice.declaration.WebComponentDeclarationContext;

/** "Import from another environment", on the table view of the Connector and Mapping tables. */
public final class ConfigImportDeclaration implements UserServiceDeclaration.OnTableView
{
	public static final String SERVICE_NAME = "ConfigImport";
	private final ServiceKey serviceKey;

	public ConfigImportDeclaration(final String pModuleName)
	{
		this.serviceKey = ServiceKey.forModuleServiceName(pModuleName, ConfigImportDeclaration.SERVICE_NAME);
	}

	@Override
	public UserService<TableViewEntitySelection> createUserService()
	{
		return new ConfigImportUserService();
	}

	@Override
	public void declareWebComponent(final WebComponentDeclarationContext pContext)
	{
		pContext.setAvailableAsToolbarAction(true);
	}

	@Override
	public void defineActivation(final ActivationContextOnTableView pContext)
	{
		pContext.includeAllDatasets();
		pContext.includeSchemaNodesMatching(ConnectorsPaths.CONNECTOR, ConnectorsPaths.MAPPING);
		// creates and updates connections and flows: the same right as the REST import
		pContext.setPermissionRule(com.on.ebx.connect.ebx.ConnectorsAccess.rule(com.on.ebx.connect.ebx.ConnectorsAccess.Right.MANAGE));
	}

	@Override
	public void defineProperties(final UserServicePropertiesDefinitionContext pContext)
	{
		pContext.setGroup(com.on.ebx.connect.ebx.ConnectorsModuleRegistration.SERVICE_GROUP);
		pContext.setLabel(Messages.getInfo(ConfigImportDeclaration.class, "configImport.label"));
		pContext.setDescription(Messages.getInfo(ConfigImportDeclaration.class, "configImport.description"));
	}

	@Override
	public ServiceKey getServiceKey()
	{
		return this.serviceKey;
	}
}
