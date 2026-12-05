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
 
## Integrantes
 
- José Manuel Camacho Castelán
- Eduardo Arévalo Sánchez
