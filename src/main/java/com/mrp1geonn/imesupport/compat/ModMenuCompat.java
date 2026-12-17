package com.mrp1geonn.imesupport.compat;

import com.mrp1geonn.imesupport.IMESupportClient;
import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Optional zero-dependency Mod Menu integration.
 * Only loaded by Fabric Loader when Mod Menu is installed; mod runs cleanly without Mod Menu or Fabric API.
 */
public final class ModMenuCompat implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return IMESupportClient::createMenuScreen;
	}
}
