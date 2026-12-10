package com.ejemplo.navidad;

import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.world.chunk.ChunkStatus;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public class MapaNavidad {
    // Tamaño del mapa
    private static final int MINX = -256, MAXX = 256, MINZ = -192, MAXZ = 192;
    private static final int GROUND = 63;
    private static final int ALTO_MAX = 260;
    private static final int SEA_Z = 150;

    // Pueblo: centro y muralla
    private static final int VX = -160, VZ = 0;
    private static final int VX1 = -220, VX2 = -98, VZ1 = -60, VZ2 = 60;

    // Montaña
    private static final int CX = 110, CZ = 0, R0 = 130, PR = 45, H = 64;
    private static final int TOP = GROUND + H;

    private static final int POR_TICK = 300;
    private static final String[] ADORNOS = {
            "red_wool", "yellow_wool", "light_blue_wool", "red_stained_glass", "sea_lantern", "gold_block"
    };

    private static final Deque<Runnable> cola = new ArrayDeque<>();
    private static final Random rnd = new Random(12);
    private static final List<int[]> reservados = new ArrayList<>(); // {x1, z1, x2, z2}
    private static MinecraftServer servidor;
    private static ServerCommandSource fuente;
    private static ServerWorld mundoActual;
    private static boolean construyendo = false;

    public static void registrar() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(CommandManager.literal("mapa")
                        .requires(src -> src.hasPermissionLevel(2))
                        .then(CommandManager.literal("navidad")
                                .executes(ctx -> ejecutar(ctx, false)))
                        .then(CommandManager.literal("borrar")
                                .executes(ctx -> ejecutar(ctx, true)))));

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (int i = 0; i < POR_TICK && !cola.isEmpty(); i++) {
                cola.poll().run();
            }
            if (construyendo && cola.isEmpty()) {
                desforzarChunks();
                construyendo = false;
            }
        });
    }

    private static int ejecutar(CommandContext<ServerCommandSource> ctx, boolean borrar) {
        ServerCommandSource src = ctx.getSource();
        if (!cola.isEmpty()) {
            src.sendError(Text.literal("Todavía hay un mapa trabajando, esperá a que termine."));
            return 0;
        }

        servidor = src.getServer();
        fuente = src;
        ServerWorld mundo = src.getWorld();
        mundoActual = mundo;
        reservados.clear();

        // Carga fija de todos los chunks del mapa hasta que termine la construcción
        for (int cx = Math.floorDiv(MINX, 16); cx <= Math.floorDiv(MAXX, 16); cx++) {
            for (int cz = Math.floorDiv(MINZ, 16); cz <= Math.floorDiv(MAXZ, 16); cz++) {
                mundo.getChunk(cx, cz, ChunkStatus.FULL, true);
                mundo.setChunkForced(cx, cz, true);
            }
        }
        construyendo = true;

        if (borrar) {
            fill(MINX, GROUND, MINZ, MAXX, ALTO_MAX, MAXZ, "air");
        } else {
            construir();
        }

        int total = cola.size();
        src.sendFeedback(() -> Text.literal(
                (borrar ? "Borrando el mapa" : "Construyendo el mapa navideño")
                        + " (" + total + " comandos). Puede tardar varios minutos."), true);
        return 1;
    }

    private static void desforzarChunks() {
        if (mundoActual == null) return;
        for (int cx = Math.floorDiv(MINX, 16); cx <= Math.floorDiv(MAXX, 16); cx++) {
            for (int cz = Math.floorDiv(MINZ, 16); cz <= Math.floorDiv(MAXZ, 16); cz++) {
                mundoActual.setChunkForced(cx, cz, false);
            }
        }
        mundoActual = null;
    }

    // ---------- Helpers ----------

    private static void cmd(String c) {
        cola.add(() -> servidor.getCommandManager().executeWithPrefix(fuente, c));
    }

    private static void fill(int x1, int y1, int z1, int x2, int y2, int z2, String bloque) {
        int ax = Math.min(x1, x2), bx = Math.max(x1, x2);
        int ay = Math.min(y1, y2), by = Math.max(y1, y2);
        int az = Math.min(z1, z2), bz = Math.max(z1, z2);
        // Tamaño de cada tanda: nunca más de 32768 bloques por comando
        int sy = Math.min(by - ay + 1, 256);
        int sz = Math.min(bz - az + 1, Math.max(1, 32768 / sy));
        int sx = Math.min(bx - ax + 1, Math.max(1, 32768 / (sy * sz)));
        for (int x = ax; x <= bx; x += sx)
            for (int y = ay; y <= by; y += sy)
                for (int z = az; z <= bz; z += sz)
                    cmd("fill " + x + " " + y + " " + z + " "
                            + Math.min(x + sx - 1, bx) + " " + Math.min(y + sy - 1, by) + " "
                            + Math.min(z + sz - 1, bz) + " minecraft:" + bloque);
    }

    private static void set(int x, int y, int z, String bloque) {
        cmd("setblock " + x + " " + y + " " + z + " minecraft:" + bloque);
    }

    // Lugar libre para árboles: no pisa muralla, casas, camino, campamentos ni montaña
    private static boolean libre(int x, int z, int m) {
        if (x < MINX + m || x > MAXX - m || z < MINZ + m || z > SEA_Z - m) return false;
        if (Math.hypot(x - CX, z - CZ) < R0 + 10 + m) return false;
        for (int[] r : reservados) {
            if (x >= r[0] - m && x <= r[2] + m && z >= r[1] - m && z <= r[3] + m) return false;
        }
        return true;
    }

    // ---------- Construcción ----------

    private static void construir() {
        // 1. Suelo: piedra abajo, nieve arriba, mar congelado al sur
        fill(MINX, 56, MINZ, MAXX, GROUND - 1, MAXZ, "stone");
        fill(MINX, GROUND, MINZ, MAXX, GROUND, MAXZ, "snow_block");
        fill(MINX, GROUND, SEA_Z, MAXX, GROUND, MAXZ, "blue_ice");

        // 2. Parches de tierra, hielo y grava para que el suelo tenga variedad
        String[] suelos = {"podzol", "dirt", "coarse_dirt", "packed_ice", "gravel"};
        for (int i = 0; i < 90; i++) {
            int px = MINX + rnd.nextInt(MAXX - MINX - 20);
            int pz = MINZ + rnd.nextInt(SEA_Z - MINZ - 20);
            fill(px, GROUND, pz, px + 6 + rnd.nextInt(10), GROUND, pz + 6 + rnd.nextInt(10),
                    suelos[rnd.nextInt(suelos.length)]);
        }

        // 3. Pueblo grande con muralla
        muralla();
        plaza();
        arbolNavidad(VX, VZ, 30);
        int[][] casas = {
                {-212, -48}, {-193, -48}, {-174, -48}, {-155, -48}, {-136, -48},
                {-212, 30}, {-193, 30}, {-174, 30}, {-155, 30}, {-136, 30},
                {-212, -22}, {-120, -22}
        };
        for (int[] c : casas) casa(c[0], c[1]);

        // 4. Camino grande desde la puerta del este hasta la montaña
        camino();

        // 5. Cabañas sueltas por el mapa
        int[][] cabanas = {{-20, -130}, {-70, -150}, {-70, 110}, {120, -160}, {230, -100}, {200, 120}};
        for (int[] c : cabanas) casa(c[0], c[1]);

        // 6. Campamentos con cofres vacíos, bosque y montaña
        campamentos(10);
        bosque();
        montana();
        espiral();
        pilares();
    }

    private static void muralla() {
        int y = GROUND + 1, h = 5;
        String m = "stone_bricks";
        fill(VX1, y, VZ1, VX2, y + h - 1, VZ1, m); // norte
        fill(VX1, y, VZ2, VX2, y + h - 1, VZ2, m); // sur
        fill(VX1, y, VZ1, VX1, y + h - 1, -7, m);  // oeste, parte norte
        fill(VX1, y, 7, VX1, y + h - 1, VZ2, m);   // oeste, parte sur
        fill(VX2, y, VZ1, VX2, y + h - 1, -7, m);  // este, parte norte
        fill(VX2, y, 7, VX2, y + h - 1, VZ2, m);   // este, parte sur (entrada abierta en medio)
        reservados.add(new int[]{VX1 - 2, VZ1 - 2, VX2 + 2, VZ2 + 2});
    }

    private static void plaza() {
        fill(VX - 12, GROUND, VZ - 12, VX + 12, GROUND, VZ + 12, "packed_ice");
        int[][] faroles = {{VX - 12, VZ - 12}, {VX + 12, VZ - 12}, {VX - 12, VZ + 12}, {VX + 12, VZ + 12}};
        for (int[] f : faroles) {
            set(f[0], GROUND + 1, f[1], "spruce_fence");
            set(f[0], GROUND + 2, f[1], "spruce_fence");
            set(f[0], GROUND + 3, f[1], "sea_lantern");
        }
    }

    private static void camino() {
        int x1 = VX2, x2 = CX - R0 + 12;
        fill(x1, GROUND, -8, x2, GROUND, 8, "packed_ice");
        fill(x1, GROUND, -9, x2, GROUND, -9, "blue_ice");
        fill(x1, GROUND, 9, x2, GROUND, 9, "blue_ice");
        reservados.add(new int[]{x1, -10, x2, 10});
    }

    private static void casa(int x, int z) {
        final int W = 13, D = 11, ALTO = 6;
        int y0 = GROUND + 1;
        int xf = x + W - 1, zf = z + D - 1, mx = x + W / 2;
        reservados.add(new int[]{x - 3, z - 3, xf + 3, zf + 3});

        // Paredes de jengibre
        fill(x, y0, z, xf, y0 + ALTO - 1, zf, "brown_terracotta");
        // Interior vacío y piso de madera
        fill(x + 1, y0 + 1, z + 1, xf - 1, y0 + ALTO - 2, zf - 1, "air");
        fill(x + 1, y0, z + 1, xf - 1, y0, zf - 1, "spruce_planks");
        // Glaseado blanco arriba de las paredes
        fill(x, y0 + ALTO - 1, z, xf, y0 + ALTO - 1, zf, "white_concrete");
        // Esquinas de madera tallada
        for (int cx : new int[]{x, xf})
            for (int cz : new int[]{z, zf})
                fill(cx, y0, cz, cx, y0 + ALTO - 2, cz, "stripped_spruce_log");
        // Techo escalonado rojo y blanco, con nieve arriba
        for (int i = 0; i < 6; i++) {
            int y = y0 + ALTO + i;
            int x1 = x - 1 + i, x2 = xf + 1 - i, z1 = z - 1 + i, z2 = zf + 1 - i;
            if (x1 > x2 || z1 > z2) break;
            String bloque = (i == 5) ? "snow_block" : (i % 2 == 0 ? "red_concrete" : "white_concrete");
            fill(x1, y, z1, x2, y, z2, bloque);
        }
        // Puerta
        set(mx, y0, z, "spruce_door[facing=south,half=lower]");
        set(mx, y0 + 1, z, "spruce_door[facing=south,half=upper]");
        // Ventanas
        for (int wx : new int[]{x + 2, xf - 2}) {
            set(wx, y0 + 2, z, "white_stained_glass");
            set(wx, y0 + 2, zf, "white_stained_glass");
        }
        for (int wz : new int[]{z + 3, zf - 3}) {
            set(x, y0 + 2, wz, "white_stained_glass");
            set(xf, y0 + 2, wz, "white_stained_glass");
        }
        // Luces y regalos
        set(mx - 2, y0 + 3, z, "sea_lantern");
        set(mx + 2, y0 + 3, z, "sea_lantern");
        set(mx - 3, y0, z - 2, "red_wool");
        set(mx - 3, y0 + 1, z - 2, "yellow_wool");
        set(mx + 3, y0, z - 2, "green_wool");
        set(mx + 4, y0, z - 2, "light_blue_wool");
    }

    // Capas de hojas que se achican hacia arriba
    private static void hojas(int x, int z, int inicio, int fin, int radioBase) {
        for (int y = inicio; y <= fin; y += 2) {
            double frac = (y - inicio) / (double) Math.max(1, fin - inicio);
            int r = (int) Math.round(radioBase * (1 - frac));
            fill(x - r, y, z - r, x + r, y + 1, z + r, "spruce_leaves");
        }
    }

    private static void arbolNavidad(int x, int z, int h) {
        int base = GROUND + 1, top = base + h, inicio = base + 4, fin = top + 2;
        hojas(x, z, inicio, fin, 10);
        fill(x - 1, base, z - 1, x, top, z, "spruce_log");
        set(x, top + 3, z, "gold_block");
        set(x, top + 4, z, "sea_lantern");
        // Adornos dentro de las hojas
        for (int i = 0; i < 160; i++) {
            double frac = rnd.nextDouble();
            int y = inicio + (int) (frac * (fin - inicio));
            int r = Math.max(0, (int) Math.round(10 * (1 - frac)) - 1);
            int ox = rnd.nextInt(2 * r + 1) - r, oz = rnd.nextInt(2 * r + 1) - r;
            set(x + ox, y, z + oz, ADORNOS[rnd.nextInt(ADORNOS.length)]);
        }
        // Regalos alrededor del árbol
        String[] regalos = {"red_wool", "green_wool", "yellow_wool", "light_blue_wool"};
        for (int i = 0; i < 16; i++) {
            double a = i * Math.PI / 8;
            int gx = (int) Math.round(x + 17 * Math.cos(a));
            int gz = (int) Math.round(z + 17 * Math.sin(a));
            set(gx, GROUND + 1, gz, regalos[rnd.nextInt(regalos.length)]);
            if (i % 2 == 0) set(gx, GROUND + 2, gz, regalos[rnd.nextInt(regalos.length)]);
        }
    }

    private static void pino(int x, int z, int h) {
        int base = GROUND + 1, top = base + h;
        hojas(x, z, base + 3, top, 5);
        fill(x, base, z, x, top, z, "spruce_log");
        set(x, top + 1, z, "snow");
        if (rnd.nextInt(3) == 0) {
            String[] c = {"red_wool", "yellow_wool", "light_blue_wool"};
            set(x + rnd.nextInt(3) - 1, top - 2, z + rnd.nextInt(3) - 1, c[rnd.nextInt(c.length)]);
        }
    }

    private static void bosque() {
        for (int x = MINX + 6; x <= MAXX - 6; x += 14) {
            for (int z = MINZ + 6; z <= SEA_Z - 12; z += 14) {
                int px = x + rnd.nextInt(9) - 4;
                int pz = z + rnd.nextInt(9) - 4;
                if (!libre(px, pz, 6)) continue;
                pino(px, pz, 16 + rnd.nextInt(11));
            }
        }
    }

    private static void campamentos(int cantidad) {
        int hechos = 0;
        for (int intento = 0; intento < 400 && hechos < cantidad; intento++) {
            int x = MINX + 20 + rnd.nextInt(MAXX - MINX - 40);
            int z = MINZ + 20 + rnd.nextInt(SEA_Z - MINZ - 40);
            if (!libre(x, z, 8)) continue;
            fill(x - 3, GROUND, z - 3, x + 3, GROUND, z + 3, "spruce_planks");
            set(x, GROUND + 1, z, "campfire");
            set(x - 2, GROUND + 1, z - 2, "chest[facing=south]");
            set(x + 2, GROUND + 1, z + 2, "chest[facing=north]");
            set(x + 2, GROUND + 1, z - 2, "chest[facing=west]");
            set(x - 2, GROUND + 1, z + 2, "chest[facing=east]");
            reservados.add(new int[]{x - 4, z - 4, x + 4, z + 4});
            hechos++;
        }
    }

    // ---------- Montaña ----------

    private static double dist(int x, int z) {
        return Math.hypot(x - CX, z - CZ);
    }

    // Altura de la montaña: escalones de 1 bloque para poder subir saltando
    private static int altura(double d) {
        if (d >= R0) return GROUND;
        if (d <= PR) return TOP;
        double t = (d - PR) / (double) (R0 - PR);
        return GROUND + (int) Math.round(H * Math.pow(1 - t, 1.2));
    }

    private static void montana() {
        for (int z = CZ - R0; z <= CZ + R0; z++) {
            int x = CX - R0;
            while (x <= CX + R0) {
                double d = dist(x, z);
                if (d >= R0) { x++; continue; }
                int h = altura(d);
                if (h <= GROUND) { x++; continue; }
                // Agrupa columnas de la misma altura en una sola orden
                int x2 = x;
                while (x2 + 1 <= CX + R0 && dist(x2 + 1, z) < R0 && altura(dist(x2 + 1, z)) == h) x2++;
                if (h > GROUND + 1) fill(x, GROUND + 1, z, x2, h - 1, z, "stone");
                fill(x, h, z, x2, h, z, d <= PR ? "blue_ice" : "snow_block");
                x = x2 + 1;
            }
        }
    }

    // Camino ancho en espiral que sube la montaña
    private static void espiral() {
        Set<String> vistos = new HashSet<>();
        int pasos = 2400, vueltas = 3;
        double rini = R0 - 6, rfin = PR + 3;
        for (int i = 0; i <= pasos; i++) {
            double t = i / (double) pasos;
            double ang = Math.PI + 2 * Math.PI * vueltas * t;
            double rp = rini + (rfin - rini) * t;
            for (int off = -3; off <= 3; off++) {
                double r = rp + off;
                int x = (int) Math.round(CX + r * Math.cos(ang));
                int z = (int) Math.round(CZ + r * Math.sin(ang));
                if (vistos.add(x + "," + z)) set(x, altura(dist(x, z)), z, "packed_ice");
            }
        }
    }

    private static void pilares() {
        // Pilar central grande
        fill(CX - 3, TOP + 1, CZ - 3, CX + 3, TOP + 20, CZ + 3, "packed_ice");
        fill(CX - 3, TOP + 21, CZ - 3, CX + 3, TOP + 21, CZ + 3, "blue_ice");
        // 8 pilares alrededor del círculo de hielo
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4;
            int x = (int) Math.round(CX + (PR - 9) * Math.cos(a));
            int z = (int) Math.round(CZ + (PR - 9) * Math.sin(a));
            fill(x, TOP + 1, z, x, TOP + 12, z, "packed_ice");
            set(x, TOP + 13, z, "blue_ice");
        }
    }
}
