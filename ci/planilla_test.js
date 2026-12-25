// Prueba el código de la planilla (assets/planilla.gs) contra una planilla simulada en memoria.
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const code = fs.readFileSync(path.join(__dirname, '../app/src/main/assets/planilla.gs'), 'utf8').replace('__CLAVE__', 'secreta');

const DAY = (iso) => new Date(iso + 'T03:00:00Z'); // medianoche en Buenos Aires
const unquote = (v) => (typeof v === 'string' && v.startsWith("'") ? v.slice(1) : v);

function sheet(name, rows, maxRows, validate) {
  const width = rows[0].length;
  const s = {
    rows, max: maxRows, getName: () => name, getMaxRows: () => s.max,
    insertRowsAfter: (_, n) => { s.max += n; }, deleteRow: (n) => { rows.splice(n - 1, 1); },
    getLastColumn: () => width,
    getLastRow: () => { let l = 0; rows.forEach((r, i) => { if (r.some((x) => x !== '')) l = i + 1; }); return l; },
    getRange: (r, c, h = 1, w = 1) => {
      assert(r + h - 1 <= s.max, 'fuera de la hoja');
      const put = (m) => {
        const flat = m.map((row) => row.map(unquote));
        if (validate) flat.forEach((row) => row.forEach((v, j) => validate(v, c + j)));
        flat.forEach((row, i) => { while (rows.length < r + i) rows.push(Array(width).fill('')); row.forEach((v, j) => { rows[r - 1 + i][c - 1 + j] = v; }); });
      };
      return {
        getValues: () => Array.from({ length: h }, (_, i) => Array.from({ length: w }, (_, j) => (rows[r - 1 + i] || [])[c - 1 + j] ?? '')),
        setValues: put, setValue: (v) => put([[v]]), setNumberFormat: () => {},
      };
    },
  };
  return s;
}

function make(max = 1000, header) {
  const cats = sheet('Categorías', [['Categoría', 'Moneda', 'Medio de pago'], ['Supermercado', 'ARS', 'Efectivo'], ['Otros', 'USD', 'Débito'], ['Salud', '', '']], 100);
  const has = (c, v) => cats.rows.slice(1).some((r) => r[c] === v);
  const g = sheet('Gastos', [header || ['Fecha', 'Descripción', 'Categoría', 'Monto', 'Moneda', 'Medio de pago', 'Notas']], max, header ? null : (v, col) => {
    if (v === '') return;
    if (col === 1 && !(Object.prototype.toString.call(v) === '[object Date]')) throw new Error('fecha rechazada');
    if (col === 3 && !has(0, v)) throw new Error('categoría rechazada');
    if (col === 4 && !(v > 0)) throw new Error('monto rechazado');
    if (col === 6 && !has(2, v)) throw new Error('medio rechazado');
  });
  const props = {};
  const ctx = vm.createContext({
    LockService: { getScriptLock: () => ({ tryLock: () => true, releaseLock() {} }) },
    PropertiesService: { getScriptProperties: () => ({ getProperty: (k) => props[k] || null, setProperty: (k, v) => { props[k] = v; } }) },
    SpreadsheetApp: { flush() {}, getActiveSpreadsheet: () => ({ getSheets: () => [g, cats], getSpreadsheetTimeZone: () => 'America/Buenos_Aires' }) },
    ContentService: { MimeType: { JSON: 1 }, createTextOutput: (t) => ({ setMimeType: () => JSON.parse(t) }) },
    Utilities: {
      parseDate: (s) => DAY(s),
      formatDate: (d) => new Date(d.getTime() - 3 * 3600e3).toISOString().slice(0, 10),
    },
  });
  vm.runInContext(code, ctx);
  const send = (ops, key = 'secreta') => ctx.doPost({ postData: { contents: JSON.stringify({ key, ops }) } });
  return { g, cats, send, ctx };
}
const f = (o) => ({ fecha: '2026-12-25', descripcion: 'Pan', categoria: 'Supermercado', monto: '1500.00', moneda: 'ARS', medio: 'Efectivo', notas: '', ...o });

// Clave
{ const p = make(); assert.strictEqual(p.send([], 'otra').error, 'clave'); assert.strictEqual(p.ctx.doPost({}).ok, false); assert.strictEqual(p.ctx.doGet().ok, true); }
// Agregar, reintento sin duplicar, editar, borrar
{
  const p = make();
  assert.strictEqual(p.send([{ id: 'a', tipo: 'add', filas: [f()] }]).resultados[0].agregadas, 1);
  p.send([{ id: 'a', tipo: 'add', filas: [f()] }]);
  assert.strictEqual(p.g.rows.length, 2);
  assert.strictEqual(p.g.rows[1][0].getTime(), DAY('2026-12-25').getTime());
  assert.strictEqual(p.g.rows[1][3], 1500);
  p.send([{ id: 'b', tipo: 'add', filas: [f({ descripcion: '=1+1', monto: '3.10' })] }]);
  assert.strictEqual(p.g.rows[2][1], '=1+1');
  let r = p.send([{ id: 'c', tipo: 'update', antes: f({ descripcion: '=1+1', monto: '3.10' }), filas: [f({ monto: '99.90', categoria: 'Mascota', medio: 'Ualá' })] }]);
  assert.deepStrictEqual(r.resultados[0], { id: 'c' });
  assert.deepStrictEqual(p.g.rows[2].slice(1), ['Pan', 'Mascota', 99.9, 'ARS', 'Ualá', '']);
  assert.strictEqual(p.cats.rows[4][0], 'Mascota');      // al final de su columna
  assert.strictEqual(p.cats.rows[3][2], 'Ualá');
  p.send([{ id: 'd', tipo: 'delete', antes: f() }]);
  assert.strictEqual(p.g.rows.length, 2); assert.strictEqual(p.g.rows[1][3], 99.9);
  r = p.send([{ id: 'e', tipo: 'delete', antes: f() }]);
  assert(r.resultados[0].problema.includes('no encontré la fila'));
}
// Mandar lo que falta respeta repetidos reales y lo escrito a mano
{
  const p = make(3);
  p.g.rows.push([DAY('2026-12-25'), 'Pan ', 'Supermercado', 1500, 'ARS', 'Efectivo', '']);
  const r = p.send([{ id: 'm', tipo: 'missing', filas: [f(), f(), f({ fecha: '2026-12-01' })] }]);
  assert.strictEqual(r.resultados[0].agregadas, 2);
  assert.strictEqual(p.g.rows.length, 4);
  assert.strictEqual(p.send([{ id: 'm2', tipo: 'missing', filas: [f(), f(), f({ fecha: '2026-12-01' })] }]).resultados[0].agregadas, 0);
}
// Un cambio que la planilla rechaza no frena a los demás
{
  const p = make();
  const r = p.send([{ id: 'x', tipo: 'add', filas: [f({ monto: '-5.00' })] }, { id: 'y', tipo: 'add', filas: [f()] }]);
  assert(r.resultados[0].problema.includes('monto rechazado'));
  assert.strictEqual(r.resultados[1].agregadas, 1);
}
// Columnas en otro orden y con una columna propia en el medio
{
  const p = make(1000, ['Monto', 'Mía', 'Fecha', 'Descripción', 'Categoría', 'Moneda', 'Medio de pago', 'Notas']);
  p.send([{ id: 'a', tipo: 'add', filas: [f()] }]);
  p.g.rows[1][1] = 'no tocar';
  p.send([{ id: 'b', tipo: 'update', antes: f(), filas: [f({ monto: '7.00' })] }]);
  assert.strictEqual(p.g.rows[1][0], 7); assert.strictEqual(p.g.rows[1][1], 'no tocar');
}
console.log('planilla.gs: todas las pruebas pasaron');
