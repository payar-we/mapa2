package com.ejemplo.navidad;

import net.fabricmc.api.ModInitializer;

public class NavidadMod implements ModInitializer {
    @Override
    public void onInitialize() {
        MapaNavidad.registrar();
    }
}
