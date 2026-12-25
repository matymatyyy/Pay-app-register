# Gastos

App Android (Kotlin + Jetpack Compose) para llevar los gastos de la planilla de Google **"Registro de gastos"**, junto con suscripciones, metas de ahorro y compras en cuotas.

## Qué hace

- **Carga rápida**: escribís el monto y tocás la categoría, y queda guardado. Lo que se repite igual se vuelve a cargar con un toque. Se abre con el botón +, con el **widget** del inicio (muestra lo gastado en el mes) o dejando apretado el ícono de la app. Todo se puede deshacer.
- **Suscripciones**: cuánto pagás por mes y por año, y cuándo se renueva cada una (mensual a anual). Cuando se renueva, la app pregunta si carga el gasto, o lo carga sola si lo activás.
- **Metas de ahorro**: cuánto falta, a qué ritmo vas, cuándo llegás y cuánto hay que poner por mes para llegar a una fecha.
- **Cuotas**: cuánto queda por pagar cada mes, con las atrasadas sumadas al mes actual. Al marcar una cuota como pagada se carga como gasto.
- **Totales** por categoría (con filtro por mes) y por mes, con **pesos y dólares siempre por separado** (no se convierten ni se suman).
- **Importar Excel**: lee el `.xlsx` exportado de Google Sheets (hoja **Gastos**, columnas Fecha, Descripción, Categoría, Monto, Moneda, Medio de pago, Notas). Reconoce las columnas por su nombre. Si importás dos veces el mismo archivo no duplica gastos. Las filas que no puede leer se cuentan y se explican.
- **Exportar a Excel** con el mismo formato: hoja `Gastos`, encabezado fijo con filtro, fecha `dd/mm/yyyy`, monto `#,##0.00`.
- **Guardado en el teléfono**, sin cuenta. Solo usa internet si conectás la planilla.

## Conexión con la planilla (opcional)

En el menú, **Conectar la planilla de Google**. La app da un código de Apps Script (`app/src/main/assets/planilla.gs`) con una clave propia, que se pega en la planilla y se implementa como aplicación web. No hace falta un proyecto de Google Cloud. Desde ahí, cada gasto que se carga, edita o borra en la app cambia también en la hoja Gastos. Sin internet, los cambios esperan y se mandan al abrir la app.

- El código solo puede tocar esa planilla (`@OnlyCurrentDoc`) y rechaza los pedidos sin la clave. La clave se genera en el teléfono y no está en el repo.
- Va de la app a la planilla. Lo que se cambia a mano en la planilla se trae con Importar Excel.

## Compilar

```bash
./gradlew assembleRelease
# APK en app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest   # pruebas del núcleo
node ci/planilla_test.js        # pruebas del código de la planilla
```

Cada push a `main` ejecuta las pruebas, compila y firma el APK, lo recorre en un emulador (`ci/ui_test.py`, que también lo instala encima de la versión 1.0) y, si todo pasa, lo publica en Releases como `build-N`. La versión `ci` guarda el APK 1.0 para probar la actualización.

## Firma

Igual que Rocola, el repo incluye una clave de desarrollo (`keystore/gastos.jks`) para poder instalar cada APK encima del anterior. Si algún día publicás en Play Store, generá una propia.

## Limitaciones

- La exportación genera solo la hoja `Gastos`; las hojas `Categorías` y `Resumen` (con fórmulas) de la planilla no se exportan. Para volver a la planilla, importá el archivo en la hoja Gastos.
- Las suscripciones, metas y cuotas viven en el teléfono: no van al Excel ni a la planilla (sí los gastos que generan).
- Una sola moneda por gasto (ARS o USD); no hay tipo de cambio.
