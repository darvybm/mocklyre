# Plantillas

Propuesta de diseño para crear casi todo en Mocklyre desde una plantilla: proyectos, recursos,
p-endpoints, streams, webhooks y escenarios. Pendiente de revisión con Darvy; la primera versión
funcional cubre solo plantillas de proyecto.

## Qué problema resuelve

Hoy cada sección tiene su forma de arrancar rápido: los streams tienen modelos (Bolsa, Sensores,
Repartidores...), los recursos tienen la plantilla de objeto (`"$person.fullName"`), los endpoints
tienen respuestas típicas (404, 401, 422...). Son útiles, pero cada una vive en su propio código,
con su propio formato, y solo se pueden usar desde la interfaz.

Lo que queremos:

- Una sola idea de plantilla para todo, con la misma experiencia en cada sección.
- Que lo que se hace en el editor visual (low code) se pueda escribir también como archivo (code), y
  al revés: ninguna cosa solo visual.
- Plantillas que imitan servicios reales (Stripe, PayPal, un login con JWT, un e-commerce) y crean
  de un golpe recursos, p-endpoints, webhooks y streams que encajan entre sí. El usuario cambia
  unas variables y, cuando el servicio real esté listo, solo cambia la URL base.

## La decisión principal: una plantilla es un documento de Mocklyre

No inventamos otro formato. Una plantilla es un documento portable de Mocklyre (el mismo de
importar y exportar: `mocklyre: 1`, `kind`, `spec`) con un bloque `template` que lo describe y
declara sus variables.

```yaml
mocklyre: 1
kind: project
template:
  id: tienda-online
  title: Tienda online
  description: Catálogo, carrito y pedidos con pagos simulados y avisos de envío.
  category: comercio
  icon: cart
  tags: [e-commerce, pagos, webhooks]
  variables:
    - key: currency
      label: Moneda
      default: MXN
      options: [MXN, USD, EUR]
    - key: storeName
      label: Nombre de la tienda
      default: Mi tienda
spec:
  name: "{{template.storeName}}"
  settings: { ... }
items:
  - kind: resource
    spec: { name: Productos, basePath: /products, fields: [...] }
  - kind: endpoint
    spec:
      {
        name: Pagar,
        method: POST,
        pathTemplate: /checkout,
        collection: Pagos,
        ...,
      }
  - kind: webhook
    spec: { name: Pedido enviado, ... }
```

Por qué así:

- **Lo que ya funciona se reutiliza entero.** Usar una plantilla es importar un documento: la vista
  previa, los conflictos (crear, copia, reemplazar, omitir), las referencias entre piezas, los
  avisos y la validación ya existen y están probados.
- **Paridad visual y código.** Todo lo que se puede exportar se puede convertir en plantilla, y
  toda plantilla se puede abrir, leer y editar como YAML o JSON.
- **Exportar una plantilla es exportar.** "Guardar como plantilla" en cualquier pieza o proyecto es
  la exportación de siempre con el bloque `template` añadido (sin secretos, como ya pasa).
- **Compartir.** Un archivo se pasa por Git, por chat o por un futuro marketplace sin conversión.

### Variables

Las variables se escriben `{{template.clave}}` en cualquier texto del documento. Al usar la
plantilla se piden en un formulario corto (etiqueta, valor por defecto, opciones o texto libre) y
se sustituyen antes de importar. No reutilizamos `{{request...}}` ni `{{faker...}}`: esas siguen
siendo variables que se resuelven en cada petición, y las de plantilla se resuelven una sola vez.

Tipos de variable para empezar: texto, opción de una lista y número. Más adelante, "secreto"
(por ejemplo la clave de firma de un webhook) que nunca se guarda en el archivo.

### Alcance de cada plantilla

El campo `kind` dice qué crea, igual que en importar:

| kind     | Crea                                                                          | Dónde se ofrece                |
| -------- | ----------------------------------------------------------------------------- | ------------------------------ |
| project  | Un proyecto nuevo con todas sus piezas y ajustes                              | Nuevo proyecto                 |
| resource | Un recurso (y, si la plantilla los trae, sus p-endpoints o webhooks de apoyo) | Recursos > Nuevo recurso       |
| endpoint | Uno o varios p-endpoints, normalmente en una colección                        | p-endpoints > Nuevo p-endpoint |
| stream   | Un stream con sus fuentes, eventos y ritmo                                    | Streams > Nuevo stream         |
| webhook  | Un webhook con su disparador y contenido                                      | Webhooks > Nuevo webhook       |
| scenario | Un escenario o una secuencia                                                  | Escenarios > Nuevo escenario   |

Una plantilla de pieza puede traer piezas de apoyo (un recurso "Pagos" con su webhook "Pago
completado"). La vista previa las muestra igual que en importar.

## Experiencia: la galería

Inspirada en las plantillas de Power Automate: tarjetas en una cuadrícula, cada una con icono,
título, una línea de qué hace y lo que crea (por ejemplo "3 recursos, 8 p-endpoints, 1 webhook").

Flujo, igual en cada sección:

1. **Nuevo X** abre la galería con "En blanco" primero y las plantillas de esa sección después.
   Filtros por categoría como pestañas con línea naranja y buscador relleno, como en el resto de
   la app.
2. Al elegir una tarjeta se ve el detalle: descripción, qué crea (lista de piezas con su icono) y
   las variables con sus valores por defecto.
3. **Usar plantilla** muestra la vista previa de importar (qué se crea, conflictos) y crea.
4. Al terminar, se abre lo creado (el proyecto, el recurso, el stream).

La galería de streams sustituye a los modelos actuales (Bolsa, Sensores, Repartidores...), que se
vuelven plantillas de stream. Las respuestas típicas del editor de endpoints (404, 401...) se
quedan donde están: son fragmentos de una respuesta, no piezas.

## De dónde salen las plantillas

1. **Incluidas.** Archivos YAML dentro del servidor (`resources/templates/*.yaml`), revisados en
   CI: cada una se importa en un proyecto vacío en una prueba, así nunca se publica una rota.
2. **Del usuario.** "Guardar como plantilla" desde el menú de cualquier pieza o proyecto. Se
   guardan en su instalación y aparecen en la galería bajo "Mis plantillas". Segunda fase.
3. **De un archivo.** Importar un archivo con bloque `template` lo trata como plantilla: pide sus
   variables antes de la vista previa. Segunda fase.
4. **Marketplace.** Más adelante, con el resto de plugins (ver la hoja de ruta de simulación).

## Lo que ya está hecho

### Plantillas de proyecto

- Plantillas incluidas en el servidor, en `mocklyre-server/src/main/resources/templates/`, una por
  archivo YAML con su bloque `template` y variables. El nombre del archivo es su id; el servidor
  las valida al arrancar y no arranca si una está mal escrita.
- `GET /api/templates?kind=project` devuelve el catálogo (sin el contenido) y
  `POST /api/templates/{id}/projects` crea un proyecto con los valores de las variables. Una variable
  que no se manda toma su valor por defecto; los valores no pueden llevar comillas, barras invertidas
  ni llaves, porque se escriben tal cual dentro de cuerpos JSON. La respuesta es la de importar.
- En **Nuevo proyecto**, "Una plantilla" muestra las plantillas en tarjetas (qué crea cada una) y
  debajo los campos de sus variables, con el valor por defecto ya puesto.

### Plantillas de recursos, p-endpoints y webhooks

- El bloque `template` lleva `galleries`: dónde se ofrece (`project`, `resource`, `endpoint`,
  `webhook`). Sin él, se ofrece donde dice su `kind`. Una plantilla puede estar en varias galerías;
  por ejemplo, Pagos tipo pasarela sale en Nuevo proyecto, en p-endpoints y en webhooks.
- `GET /api/templates?kind=resource` (o `endpoint`, `webhook`) da las de esa galería y
  `POST /api/projects/{projectId}/templates/{id}` agrega sus piezas al proyecto. Es importar: una
  pieza cuya ruta o nombre ya existe llega como copia (`/users-2`) y lo que apunta a ella sigue a la
  copia; los ajustes del proyecto no se tocan.
- En la app, la galería se abre desde la pastilla de cada sección ("Empezar desde una plantilla") o
  desde "Usar una plantilla" en el diálogo de Nuevo recurso, Nuevo p-endpoint y Nuevo webhook. Vive
  en la URL (`?templates=1`).
- Los webhooks de las plantillas llegan pausados, para no enviar nada a una URL de ejemplo.
- Plantillas incluidas:

| Galería    | Plantillas                                                                   |
| ---------- | ---------------------------------------------------------------------------- |
| Proyecto   | Tienda online, Autenticación con JWT, Pagos tipo pasarela                    |
| Recursos   | Usuarios, Productos, Tareas, Blog con comentarios                            |
| p-endpoints| Pagos tipo pasarela, Autenticación con JWT, Envío de correos, Salud del servicio |
| Webhooks   | Pagos tipo pasarela, Latido programado, Evento de prueba, Pedido enviado     |

- Streams y escenarios mantienen sus modelos de siempre (Bolsa, Sensores, Red lenta...) en su
  diálogo de creación; pasarlos a esta galería queda para después del MVP.

## Decisiones

1. La plantilla es el mismo documento de importar con un bloque `template`.
2. La galería es un diálogo en cada sección; no hay página propia de Plantillas por ahora.
3. Nombres genéricos ("Pagos tipo pasarela"), nunca la marca de un servicio real.
4. "Mis plantillas" (guardar las propias) queda para después del MVP; dónde se guardan se decide
   entonces.
