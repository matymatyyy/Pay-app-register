# Gastos

App Android (Kotlin + Jetpack Compose) para llevar el registro de gastos de la planilla de Google **"Registro de gastos"**, con el mismo esquema de proyecto, Gradle y CI que Rocola.

## Qué hace

- **Importar Excel**: lee el `.xlsx` exportado de Google Sheets (hoja **Gastos**, columnas Fecha, Descripción, Categoría, Monto, Moneda, Medio de pago, Notas). Reconoce las columnas por su nombre, así que el orden no importa. Acepta fechas reales o escritas (`dd/mm/yyyy`, `yyyy-mm-dd`), y montos numéricos o escritos (`1.234,56`). Si importás dos veces el mismo archivo no duplica gastos. Las filas que no puede leer se cuentan y se explican.
- **Cargar a mano** con los mismos campos; se pueden editar y borrar. Categorías y medios de pago traen los de tu hoja "Categorías" y suman los que vayas usando.
- **Guardado en el teléfono**: un archivo privado de la app, sin cuenta ni internet.
- **Totales** por categoría (con filtro por mes) y por mes, con **pesos y dólares siempre por separado** (no se convierten ni se suman).
- **Exportar a Excel** con el mismo formato: hoja `Gastos`, encabezado fijo con filtro, fecha `dd/mm/yyyy`, monto `#,##0.00`.

No pide ningún permiso: usa el selector de archivos del sistema.

## Compilar

```bash
./gradlew assembleRelease
# APK en app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest   # pruebas del núcleo (Excel, montos, totales)
```

Cada push a `main` ejecuta las pruebas, compila y firma el APK en GitHub Actions y lo publica en la versión **Compilación de prueba** (Releases).

## Firma

Igual que Rocola, el repo incluye una clave de desarrollo (`keystore/gastos.jks`) para poder instalar cada APK encima del anterior. Si algún día publicás en Play Store, generá una propia.

## Limitaciones

- La exportación genera solo la hoja `Gastos`; las hojas `Categorías` y `Resumen` (con fórmulas) de la planilla no se exportan. Para volver a la planilla, importá el archivo en la hoja Gastos.
- Una sola moneda por gasto (ARS o USD); no hay tipo de cambio.
