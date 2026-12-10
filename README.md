# P2P tipo BitTorrent
 
Proyecto Final de Programación de Redes
 
## Objetivo
 
Desarrollar en Java un sistema para compartir archivos entre varias computadoras (peers),
coordinadas por un servidor central (tracker). Los archivos se dividen en bloques que se
verifican con SHA-256, se descargan en paralelo desde varios peers y la descarga se puede
retomar si se interrumpe.
 
El proyecto usa sockets TCP, UDP unicast, UDP multicast, SSL/TLS y una base de datos relacional.
 
## Funcionalidades
 
- Inicio de sesión seguro con el tracker (SSL/TLS).
- Publicar un archivo dividiéndolo en bloques con su hash SHA-256.
- Buscar archivos y ver qué peers los tienen.
- Descargar bloques en paralelo desde varios peers (TCP).
- Verificar cada bloque y volver a pedir los que lleguen dañados.
- Retomar descargas interrumpidas.
- Avisar al tracker que el peer sigue activo (UDP).
- Descubrir peers en la red local (multicast).
- Guardar usuarios, archivos y peers en la base de datos.
- Panel de administración para ver peers y archivos.
 
## Uso actual

Compilar con `scripts\build.bat` (o `scripts/build.sh`). Cada peer comparte una carpeta y se
anuncia por multicast:

```
java -cp out peer.PeerNode <carpetaCompartida> <puertoTCP>
Por ejemplo:
  Nodo Peer en la carpeta peerA en el puerto 6001:
    java -cp out peer.PeerNode peerA 6001
```

Comandos de la consola: `archivos`, `peers`, `mios`, `descargar <n|fileId>`, `anunciar`, `salir`.
Lo descargado se guarda en la carpeta compartida y se vuelve a anunciar, así el peer pasa a ser fuente.

### Ejecucion con Tracker y heartbeat UDP

```
java -cp out tracker.Tracker [puertoUDP]                       (por defecto 5000)
java "-Dtracker=<ipTracker>[:puerto]" -cp out peer.PeerNode <carpeta> <puertoTCP>
```

En PowerShell, cualquier `-D...` cuyo valor tenga puntos (una IP, `-Dcorrupt=0.3`) va entre comillas;
si no, PowerShell lo parte en el punto y Java falla con `Could not find or load main class`.

- El peer manda `HB <peerId> <puertoTCP>` por UDP cada 10 s y `BYE <peerId>` al cerrar bien.
- El tracker responde `ACK`, así el peer avisa si el tracker deja de oírlo (comando `tracker` en el peer).
- El tracker toma la IP del datagrama y marca CAÍDO a quien pase 30 s sin latir. Comando `peers`
  en su consola para ver el estado. Por ahora el estado vive en memoria (`tracker.PeerRegistry`);
  los puntos donde irá la base de datos están marcados con `BD:`.
- Sin `-Dtracker` el peer funciona igual, solo con multicast.
- En Windows hay que permitir a Java recibir UDP en el puerto del tracker.

### Descubrimiento por multicast

- Grupo `239.255.42.99:4446`, TTL 1 (solo LAN). Se cambia con `-Dp2p.mcast.group`, `-Dp2p.mcast.port`,
  `-Dp2p.mcast.ttl` y `-Dp2p.mcast.iface=<nombre o IP>` (útil si hay adaptadores virtuales o VPN).
- Mensajes de texto UTF-8 (`discovery.Announcement`):
  - `HELLO` al arrancar; los demás contestan en seguida con su `ANNOUNCE`.
  - `ANNOUNCE` cada 10 s con `peerId`, `tcpPort`, `round` y una línea `f=fileId;tamaño;bloques;nombre`
    por archivo. Si no caben en ~1024 bytes se reparten en varios datagramas con el mismo `round`.
  - `BYE` al salir.
- La IP del peer se toma del datagrama recibido, no de lo que el peer dice de sí mismo.
- `discovery.PeerDirectory` guarda qué peers tienen cada `fileId` y quita los que pasan 30 s sin anunciarse.
  Puede usarse en modo solo escucha (`MulticastService.passive`) desde el tracker.

### Descarga paralela

`peer.ParallelDownloader` abre una conexion por cada peer que tiene el archivo:

- Un coordinador lleva los bloques estan pendientes, en vuelo o terminados.
- Cada worker pide su `HAVE`, toma el bloque pendiente mas raro que ese peer tenga (rarest-first),
  lo verifica con SHA-256 y lo escribe en su posicion. Los peers rapidos acaban bajando mas bloques.
- Un bloque daniado o un peer caido devuelven el bloque a la cola para otro peer. Un peer con 3 bloques dañados queda vetado.
- Se descarga a `<nombre>.downloading'` y se renombra al terminar.

Sin multicast, con los peers a mano:
`java -cp out peer.PeerClient <fileId> host1:puerto host2:puerto [-o carpeta]`

Modos de prueba del servidor: `-Dcorrupt=0.3` (daña ~30 % de los bloques) y `-Ddelay=50`
(espera 50 ms por bloque, para ver el reparto entre peers).

### Interfaz grafica

```
java -cp out gui.PeerApp
```

Al abrir se elige la carpeta compartida, el puerto y, si se quiere, la IP del tracker. La ventana tiene
cuatro secciones: Explorar la red (archivos de los demas peers y boton Descargar), Mis archivos,
Peers conectados y Actividad (el detalle tecnico). Para probar varios peers en la misma PC basta con
abrir la aplicacion varias veces: cada una propone su propio puerto y su propia carpeta en `compartidos/`.
La ventana recuerda la carpeta, el puerto y el tracker en `config/peer.properties` (no se sube al repositorio).

Si una descarga se interrumpe, el archivo parcial (`.downloading`) se conserva y al volver a descargar solo se
piden los bloques que faltan. Si ya existe un archivo con el mismo nombre, el nuevo se guarda como `nombre (1).ext`.
Todos los peers usan bloques de 256 KB para que un mismo archivo tenga el mismo `fileId` en toda la red.

## Integrantes
 
- José Manuel Camacho Castelán
- Eduardo Arévalo Sánchez
