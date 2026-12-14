# Fallos encontrados con las pruebas de estrés

Lo que encontraron los escenarios de [`stress/`](../stress/README.md), por gravedad. Cada fallo
dice cómo se ve, por qué pasa, cómo repetirlo y en qué estado está. Al encontrar uno nuevo se añade
aquí; al corregirlo se cambia su estado y se anota el resultado de repetir su escenario.

Primera corrida: 14 de diciembre de 2026, sobre el commit `288c85b`. El servidor corría en Docker
con 4 CPU y 1.5 GB, y PostgreSQL con 2 CPU y 1 GB. Las cifras son de esa máquina, que tenía otros
servicios activos: sirven para comparar corridas entre sí, no como medida absoluta.

Después de los arreglos, el mismo día: pasan 22 de los 23 escenarios que se repitieron, con la carga
normal (`webhook-burst` no, porque el fallo 5 está pospuesto). El que no pasa es `large-list`, por
el fallo 7.

Tras las optimizaciones (rutas en memoria, Java recortado y tope de memoria), la app corre con 1 GB:
pasan 23 de los 25. Los otros dos son `large-list` (fallo 7) y `webhook-burst` (fallo 5).

## Resumen

| # | Fallo | Gravedad | Escenario | Estado |
| --- | --- | --- | --- | --- |
| 1 | Una pestaña del inspector que deja de leer congela todos los mocks | Crítica | `inspector-viewers` | Corregido |
| 2 | Crear registros a la vez, sin id, responde 500 y 409 | Alta | `create-ids` | Corregido |
| 3 | Se pierden cambios simultáneos a un registro | Alta | `lost-updates` | Corregido |
| 4 | Los campos únicos admiten valores repetidos | Alta | `unique-field` | Corregido |
| 5 | Los webhooks que pasan de 20 por segundo se pierden sin aviso | Alta | `webhook-burst` | Pospuesto |
| 6 | La limpieza del inspector se bloquea a sí misma | Alta | `soak`, `inspector-prune` | Corregido |
| 7 | Crear, ordenar y filtrar es lento en listas grandes | Media | `large-list` | Corregido en parte |
| 8 | Las lecturas van lentas hasta un minuto después de generar una lista grande | Media | `large-list` | Corregido |
| 9 | Llamar a un proyecto mientras se borra responde 500 | Media | `project-churn` | Corregido |
| 10 | Importar el mismo proyecto varias veces a la vez responde 409 | Baja | `import-export` | Corregido |
| 11 | Muchos inicios de sesión a la vez frenan los mocks | Baja | `sign-in-burst` | Corregido |
| 12 | Un recurso creado con `records: []` recibe 20 registros | Baja | Ninguno | Corregido |
| 13 | Un carácter nulo en un registro impide filtrar y ordenar su lista | Media | Ninguno | Corregido |
| 14 | Se pierden registros creados mientras se editan los campos del recurso | Media | Ninguno | Corregido |

## 1. Una pestaña del inspector que deja de leer congela todos los mocks

**Qué se ve.** Con cinco inspectores abiertos y uno que no lee, los mocks dejaron de responder 30
segundos: 20 peticiones terminaron en 500 y otras 20 esperaron 30 s. Afecta a todos los proyectos,
no solo al del inspector. Se repitió igual en las dos corridas.

**Por qué.** `RequestLogService` publica cada petición a los inspectores en `afterCommit`, cuando la
transacción todavía retiene su conexión a la base. `SseEmitter.send` espera a que el navegador lea;
si no lee, la conexión queda retenida. Con las 10 conexiones del pool así, nadie más puede usar la
base (`HikariPool-1 - Connection is not available, request timed out after 30000ms`).

**Arreglo.** Cada inspector tiene su cola, con un tope de 256 eventos, y un hilo que la envía.
Publicar solo deja el evento en la cola, así que nunca espera. Si la cola se llena se descartan los
más viejos; siguen en la lista del inspector, que los lee de la base.

**Resultado.** Con un inspector sin leer, todas las peticiones responden y ninguna tarda más de 0.5
s.

## 2. Crear registros a la vez, sin id, responde 500 y 409

**Qué se ve.** De 1000 `POST` de 20 clientes a un recurso con id entero, 759 no se crearon: 505
respondieron 500 y 254 respondieron 409 (`A record with id 24 already exists`), aunque ninguno
enviaba un id.

**Por qué.** `ResourceEngine.nextId` toma el mayor id y le suma uno, sin nada que impida que otra
petición lea el mismo. Las que llegan después chocan con la comprobación (409) o con la restricción
`uk_resource_records_key` (500).

**Arreglo.** `RecordNumbers` recuerda los ids y posiciones que acaba de dar hasta que termina la
transacción que los usa, y toma el mayor entre ese y el de la base. La restricción única sigue como
última defensa, por si hay otro servidor: si la base rechaza el id, la petición se repite hasta 3
veces. No se usó un contador guardado porque todas las altas de una lista esperarían por su fila.

**Resultado.** 1000 de 1000 creados, con ids distintos. La velocidad no baja: 118 a 129 por segundo
con el servidor recién arrancado, frente a 104 a 106 con el código original.

## 3. Se pierden cambios simultáneos a un registro

**Qué se ve.** Ocho clientes cambian a la vez un campo distinto del mismo registro. Los ocho `PATCH`
responden 200, pero 413 de 480 cambios no quedaron guardados.

**Por qué.** `ResourceEngine.updateRecord` lee el registro, cambia el campo y escribe el registro
completo. El último en escribir deshace lo que los demás cambiaron después de su lectura.

**Arreglo.** Modificar, reemplazar o borrar lee la fila con bloqueo, y lo mantiene hasta guardar.
Quien cambia otro registro no espera. Como las que esperan retienen su conexión a la base, cada
recurso usa como mucho la mitad de las conexiones para escribir (`WriteSlots`): sin ese tope, leer
otro proyecto tardaba 1.4 s mientras muchos escribían en uno.

**Resultado.** Los 480 cambios quedan guardados. En `busy-resource`, otro proyecto responde en 95 ms
(p95) mientras 60 clientes escriben en el ocupado, frente a 82 ms sin ellos.

## 4. Los campos únicos admiten valores repetidos

**Qué se ve.** Diez `POST` a la vez con el mismo correo en un campo único: en 58 de 60 intentos
entró más de uno, y en el peor caso los diez.

**Por qué.** `checkUnique` busca el valor y después inserta. Dos peticiones que buscan a la vez no
se ven entre sí, y la base no tiene restricción porque los campos viven dentro de un documento JSON.

**Arreglo.** Un bloqueo de PostgreSQL por recurso, campo y valor mientras se comprueba y se guarda
(`RecordLocks`). Solo esperan quienes envían el mismo valor. Se toman siempre en el mismo orden,
para que dos registros con dos campos únicos no se bloqueen entre sí.

**Resultado.** En los 60 intentos entra uno y los otros nueve reciben 409.

## 5. Los webhooks que pasan de 20 por segundo se pierden sin aviso

**Qué se ve.** De 200 registros creados en medio segundo llegaron 28 webhooks; de 2000, llegaron
139. Los demás no aparecen en las entregas del panel ni en el log.

**Por qué.** `WebhookRuntime.fire` descarta lo que pasa de `mocklyre.webhooks.per-second`. Los
cuenta (`dropped`), pero ese número no se muestra en ninguna parte y la documentación no menciona el
límite.

**Arreglo propuesto.** Mantener el ritmo y poner en espera lo que sobra, guardado en la base, para
que todo aviso por un registro, un horario o a mano se entregue o aparezca como fallido. Un stream
más rápido que su webhook no puede vaciar esa cola nunca: ahí, avisar al configurarlo y mostrar
cuántos eventos se omitieron.

**Estado.** Pospuesto: hay que definir primero cómo debe comportarse con mucha carga.

## 6. La limpieza del inspector se bloquea a sí misma

**Qué se ve.** Pausas de 1, 2 y 3 segundos justos, peticiones que no aparecen en el inspector y
`deadlock detected` en PostgreSQL. Es intermitente: 16 bloqueos en la primera medición, 6 en un
`soak` normal y ninguno en la corrida pesada.

**Por qué.** Cada petición borra las que pasan de 500 en su misma transacción. Varios borrados a la
vez toman las mismas filas; si lo hacen en distinto orden, se bloquean, y PostgreSQL tarda 1 segundo
en notarlo. Mientras, ocupan las conexiones que necesitan los mocks.

**Arreglo.** Guardar una petición ya no borra nada. `RequestLogStore` limpia cada 5 segundos,
desde un solo hilo, los proyectos que recibieron peticiones. Entre una limpieza y otra un proyecto
puede tener más de 500.

**Resultado.** Ningún bloqueo en las corridas normal y pesada, con 510 a 622 peticiones por segundo.

## 7. Crear, ordenar y filtrar es lento en listas grandes

**Qué se ve.** Con 99 000 registros y 5 clientes, ordenar tarda entre 1.3 y 2.5 s (p95) y filtrar
entre 1.6 y 4 s. Crear un registro, con un solo cliente, tarda entre 0.3 y 1.7 s.

**Por qué.** Ordenar y filtrar interpretan el JSON de todos los registros. Crear recorre la lista
dos veces: para contarla, por el tope de registros, y para encontrar el mayor id.

**Arreglo.** Crear ya no recorre la lista: el mayor id sale de un índice, y los registros solo se
cuentan cuando sus posiciones indican que la lista puede estar llena. Para ordenar y filtrar, cada
registro guarda sus campos ya interpretados en una columna `jsonb` que calcula la base (`fields`).
El texto original se queda, porque `jsonb` no conserva el orden de los campos.

**Resultado.** Con 99 000 registros (p95):

| Operación | Antes | Ahora |
| --- | --- | --- |
| Crear un registro, 1 cliente | 0.3 a 1.7 s | 17 ms |
| Ordenar, 5 clientes | 1.3 a 2.5 s | 1.0 s |
| Filtrar, 5 clientes | 1.6 a 4 s | 0.6 s |

Ordenar y filtrar siguen por encima del medio segundo que pide el escenario, porque recorren la
lista entera. Con la columna nueva, restaurar 90 000 registros bajo carga tarda unos 32 s en vez de
30.

**Qué falta decidir.** Un índice de todos los valores aceleraría los filtros que devuelven pocos
registros, pero no ordenar, y en la prueba cargar 100 000 registros pasó de 4.4 s a entre 18 y 26 s.

**Por qué importa.** Simular una tienda con 100 000 compras al día pide unas 12 por segundo en hora
pico; ahora una lista casi llena admite unas 80 con un solo cliente. Esa tienda sigue llenando en un
día el tope por defecto de 100 000 registros.

## 8. Las lecturas van lentas hasta un minuto después de generar una lista grande

**Qué se ve.** En una base recién creada, leer un registro por su id tarda 91 ms tras generar
99 000. Unos 50 segundos después baja solo a 8 ms.

**Por qué.** PostgreSQL todavía tiene las estadísticas de la tabla pequeña y usa el índice de
posición, que lee los 99 000 registros para descartar 98 999. Se corrige cuando el autoanálisis
pasa.

**Arreglo.** `RecordStatistics` ejecuta `ANALYZE` en segundo plano tras escribir una lista de 1000
registros o más, una sola vez para todas las que se escriban en ese momento.

**Resultado.** Recién generados 99 000, leer uno tarda 22 ms (p95, con 5 clientes).

## 9. Llamar a un proyecto mientras se borra responde 500

**Qué se ve.** 28 de 12 650 llamadas en la corrida normal y 169 de 33 016 en la pesada.

**Por qué.** `ResourceEngine.handle` vuelve a buscar el proyecto con `orElseThrow`, y puede haberse
borrado desde que se eligió la ruta. Además, el inspector intenta guardar la petición de un proyecto
que ya no existe y deja un aviso en el log.

**Arreglo.** Se responde el mismo 404 que da un proyecto que no existe, y el inspector no guarda
peticiones de un proyecto que se está borrando.

**Resultado.** 10 866 llamadas en la corrida normal y 24 418 en la pesada, sin ningún 500 ni
avisos en el log.

## 10. Importar el mismo proyecto varias veces a la vez responde 409

**Qué se ve.** De 3 importaciones simultáneas falló 1; de 6, fallaron 3. Las que entran quedan
completas.

**Por qué.** `PortabilityService.freeName` busca un nombre libre y después crea el proyecto. Varias
importaciones encuentran libre el mismo.

**Arreglo.** El nombre se busca y se usa en una misma transacción, por turnos entre quienes crean o
renombran proyectos de la misma persona (un bloqueo en su fila de `users`). Así ninguno choca, y
reintentar tras el rechazo de la base, que se probó primero, dejaba avisos en el log. También cierra
el caso de crear a la vez "Tienda" y "TIENDA", que la restricción no detecta.

**Resultado.** Entran las 6 importaciones simultáneas de 30 000 registros, sin avisos en el log.

## 11. Muchos inicios de sesión a la vez frenan los mocks

**Qué se ve.** Mientras entran 40 personas a la vez, los mocks tardan unos 900 ms durante un
segundo. Con 200, hasta 4.7 s durante 6 segundos.

**Por qué.** Comprobar una contraseña con bcrypt es costoso a propósito, y sin límite ocupa todas
las CPU.

**Arreglo.** Se comprueban a la vez tantas contraseñas como la mitad de las CPU; las demás esperan
su turno.

**Resultado.** Mientras entran 40 personas, los mocks responden en 49 ms (p95). Con 200, en 65 ms;
todas entran en 11 segundos.

## 12. Un recurso creado con `records: []` recibe 20 registros

**Qué se ve.** El esquema dice que los registros se generan cuando `records` no viene. Con una lista
vacía también se generan, así que no se puede crear un recurso vacío en un solo paso.

**Arreglo.** Se generan solo cuando `records` no viene. La app nunca dependió de lo contrario, e
importar un recurso exportado sin registros los sigue generando.

**Resultado.** Comprobado con una prueba del servidor.

## 13. Un carácter nulo en un registro impide filtrar y ordenar su lista

**Qué se ve.** Si un registro contiene el carácter nulo (`\u0000`), filtrar u ordenar su lista
responde 500. Ya pasaba antes; se descubrió al corregir el fallo 7.

**Por qué.** PostgreSQL no admite ese carácter en un texto.

**Arreglo.** Se omite al filtrar y ordenar; el registro lo conserva.

**Resultado.** Comprobado con una prueba del servidor.

## 14. Se pierden registros creados mientras se editan los campos del recurso

**Qué se ve.** Editar los campos reescribe la lista. Un registro creado entre que se lee y que se
reemplaza desaparece, aunque su `POST` respondió 201. Ya pasaba antes; se descubrió al corregir el fallo 3.

**Arreglo.** Editar los campos, añadir un archivo a la lista y restaurar un borrado masivo tienen la
lista para ellos solos mientras duran; las demás escrituras esperan (`RecordLocks`).

**Resultado.** Comprobado con una prueba del servidor.

## Lo que aguantó

- **Streams.** 1000 clientes SSE a 500 eventos por segundo y 300 clientes WebSocket a 200, sin
  huecos ni cambios de orden. Un cliente que no lee no afecta a los demás.
- **Conector a PostgreSQL.** 15 000 registros entregados, ninguno perdido ni repetido.
- **Uso continuo.** 8 minutos con 15 proyectos y 50 clientes: 228 000 respuestas, todas las
  esperadas, y el mismo tiempo de respuesta al final que al principio.
- **Comprobaciones para pruebas.** "Fallar las primeras N" y el límite de peticiones por minuto son
  exactos con cientos de clientes.
- **Snapshots y regeneración.** Nunca se ve una lista a medias.
- **Conteo de uso.** 30 000 de 30 000.

## Límites medidos

- **Capacidad.** Entre 900 y 1 430 peticiones por segundo en un listado de un recurso, que lee la base,
  y unas 4 500 en un p-endpoint, que no la toca. Con más clientes nadie queda sin respuesta, pero
  esperan más.
- **Memoria.** En una corrida completa la app llega a 663 MB. `compose.yaml` le pone un tope de 1 GB
  (`MOCKLYRE_MEMORY`) y Java usa el 60 % para datos; el resto de Java ocupa unos 300 MB más.
- **Inspector.** Las peticiones esperan en memoria y se guardan juntas cada segundo; de una ráfaga
  solo se guardan las 500 que el inspector conserva. Antes cada una costaba unas 8 consultas y
  limitaba los p-endpoints a unas 300 por segundo. A cambio, si el servidor se cierra de golpe se
  pierden el último segundo del inspector y los 2 últimos de las estadísticas; un apagado normal lo
  guarda todo. Las que esperan ocupan como mucho un 6 % de la memoria de Java: pasado ese punto, se
  descartan las más viejas del proyecto que más ocupa.
- **Importaciones grandes.** Mientras entran 6 proyectos de 30 000 registros a la vez (15 segundos),
  los mocks tardan entre 1 y 2 s (p95). Antes pasaba lo mismo con solo 2 de las 6.
- **WebSocket.** Con 300 clientes a 200 eventos por segundo (60 000 mensajes por segundo) llegan
  entre la mitad y todos, según cuánta CPU deje libre la máquina. Con y sin los arreglos es igual.
- **Latencia simulada.** Con 500 clientes esperando, una petición rápida tarda unos 250 ms (p95), en
  el límite de lo que pide el escenario: unas corridas lo pasan y otras no.

## Falsas alarmas

Para no volver a investigarlas:

- **WebSocket con 300 clientes parecía recibir 517 de 4000 eventos.** Un solo proceso de Node no
  alcanza a leer tantos mensajes. Repartidos en varios procesos llegan todos.
- **Los primeros escenarios de una corrida salen hasta 4 veces más lentos.** Es el servidor recién
  arrancado, que Java todavía no ha optimizado. Corrido solo, `import-export` no llega a la velocidad
  que pide, ni con el código original. Conviene comparar siempre corridas con los mismos escenarios.
- **`create-ids` parecía guardar registros de más.** Eran los 20 iniciales del fallo 12.
