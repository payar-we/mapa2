# Mapa Navideño (Fabric 1.21.1)

Comando: /mapa navidad (requiere permiso de operador, nivel 2)

## Compilar
1. Instalá Java 21 y Gradle, o generá el wrapper con: gradle wrapper --gradle-version 8.8
2. Desde esta carpeta: ./gradlew build   (en Windows: gradlew.bat build)
3. El jar queda en build/libs/navidad-1.0.0.jar

## Usar
1. Poné el jar en la carpeta mods junto con Fabric API 1.21.1.
2. Usá un mundo nuevo. El comando borra la zona de x -150 a 150, z -150 a 150, y 64 a 138.
3. Escribí /mapa navidad y esperá uno o dos minutos.
4. Teletransportate con /tp @s -115 64 1 (pueblo) o /tp @s 60 133 0 (cima).

Si el build falla por versiones, revisá gradle.properties (yarn, loader y fabric-api para 1.21.1).
