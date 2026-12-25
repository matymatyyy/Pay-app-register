/**
 * Recibe los gastos de la app Gastos y los anota en la hoja "Gastos" de esta planilla.
 * Solo puede tocar esta planilla, y solo responde a quien tenga la clave.
 * @OnlyCurrentDoc
 */
const CLAVE = '__CLAVE__';

const COLUMNAS = {
  fecha: ['fecha'], descripcion: ['descripcion'], categoria: ['categoria'], monto: ['monto'],
  moneda: ['moneda'], medio: ['medio de pago', 'medio'], notas: ['notas', 'nota'],
};

function doGet() {
  return responder({ ok: true, mensaje: 'La conexión con la app Gastos está lista.' });
}

function doPost(e) {
  let pedido;
  try { pedido = JSON.parse(e.postData.contents); } catch (err) { return responder({ ok: false, error: 'pedido inválido' }); }
  if (!pedido || pedido.key !== CLAVE) return responder({ ok: false, error: 'clave' });
  const turno = LockService.getScriptLock();
  if (!turno.tryLock(20000)) return responder({ ok: false, error: 'ocupada' });
  try {
    const props = PropertiesService.getScriptProperties();
    const hechas = JSON.parse(props.getProperty('hechas') || '[]');
    const planilla = SpreadsheetApp.getActiveSpreadsheet();
    const resultados = [];
    (pedido.ops || []).forEach(function (op) {
      // Si la app reintenta algo que ya se anotó, no se repite.
      if (hechas.indexOf(op.id) >= 0) { resultados.push({ id: op.id }); return; }
      let r;
      try { r = aplicar(planilla, op); SpreadsheetApp.flush(); } catch (err) {
        r = { problema: nombre(op) + ': ' + (err && err.message ? err.message : err) };
      }
      r.id = op.id;
      resultados.push(r);
      hechas.push(op.id);
      props.setProperty('hechas', JSON.stringify(hechas.slice(-300)));
    });
    return responder({ ok: true, resultados: resultados });
  } catch (err) {
    return responder({ ok: false, error: String(err && err.message ? err.message : err) });
  } finally {
    turno.releaseLock();
  }
}

function responder(o) {
  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);
}

function nombre(op) {
  const f = (op.filas && op.filas[0]) || op.antes || {};
  return f.descripcion || f.categoria || 'Un gasto';
}

function normal(s) {
  return String(s).normalize('NFD').replace(/[\u0300-\u036f]/g, '').trim().toLowerCase();
}

function abrir(planilla) {
  const hoja = planilla.getSheets().filter(function (h) { return normal(h.getName()) === 'gastos'; })[0];
  if (!hoja) throw new Error('No encontré la hoja Gastos');
  const ancho = Math.max(1, hoja.getLastColumn());
  const alto = Math.max(1, hoja.getLastRow());
  const valores = hoja.getRange(1, 1, alto, ancho).getValues();
  const titulos = valores[0].map(normal);
  const col = {};
  Object.keys(COLUMNAS).forEach(function (k) {
    col[k] = titulos.findIndex(function (t) { return COLUMNAS[k].indexOf(t) >= 0; });
  });
  if (col.fecha < 0 || col.monto < 0) throw new Error('No encontré los encabezados Fecha y Monto en la fila 1');
  return { hoja: hoja, ancho: ancho, valores: valores, col: col, zona: planilla.getSpreadsheetTimeZone() };
}

/** Texto que identifica una fila, igual para la planilla y para la app. */
function huella(f) {
  return [f.fecha, f.descripcion, f.categoria, Number(f.monto).toFixed(2), f.moneda || 'ARS', f.medio, f.notas]
    .map(function (x) { return String(x == null ? '' : x).trim(); }).join('\u0001');
}

function leerFila(t, fila) {
  const f = {};
  Object.keys(t.col).forEach(function (k) { f[k] = t.col[k] < 0 ? '' : fila[t.col[k]]; });
  if (Object.prototype.toString.call(f.fecha) === '[object Date]') {
    f.fecha = Utilities.formatDate(f.fecha, t.zona, 'yyyy-MM-dd');
  } else {
    const m = String(f.fecha).match(/^(\d{1,2})[\/.-](\d{1,2})[\/.-](\d{4})$/);
    if (m) f.fecha = m[3] + '-' + ('0' + m[2]).slice(-2) + '-' + ('0' + m[1]).slice(-2);
  }
  return f;
}

function buscar(t, f) {
  const h = huella(f);
  for (let i = t.valores.length - 1; i >= 1; i--) if (huella(leerFila(t, t.valores[i])) === h) return i + 1;
  return -1;
}

/** Un texto que empieza como fórmula o número se guarda tal cual, como texto. */
function comoTexto(s) {
  s = String(s == null ? '' : s);
  return /^[=+\-@'$\d]/.test(s) ? "'" + s : s;
}

function valorDe(t, k, f) {
  if (k === 'fecha') return Utilities.parseDate(f.fecha, t.zona, 'yyyy-MM-dd');
  if (k === 'monto') return Number(f.monto);
  if (k === 'moneda') return f.moneda || 'ARS';
  return comoTexto(f[k]);
}

function escribir(t, numero, f) {
  Object.keys(t.col).forEach(function (k) {
    if (t.col[k] < 0) return;
    const celda = t.hoja.getRange(numero, t.col[k] + 1);
    if (k === 'fecha') celda.setNumberFormat('dd/mm/yyyy');
    if (k === 'monto') celda.setNumberFormat('#,##0.00');
    celda.setValue(valorDe(t, k, f));
  });
}

function agregar(planilla, t, filas) {
  if (!filas.length) return;
  filas.forEach(function (f) { completarListas(planilla, f); });
  let ultima = 1;
  t.valores.forEach(function (v, i) { if (v.some(function (x) { return x !== '' && x !== null; })) ultima = i + 1; });
  const faltan = ultima + filas.length - t.hoja.getMaxRows();
  if (faltan > 0) t.hoja.insertRowsAfter(t.hoja.getMaxRows(), faltan + 100);
  const matriz = filas.map(function (f) {
    const fila = [];
    for (let i = 0; i < t.ancho; i++) fila.push('');
    Object.keys(t.col).forEach(function (k) { if (t.col[k] >= 0) fila[t.col[k]] = valorDe(t, k, f); });
    return fila;
  });
  t.hoja.getRange(ultima + 1, t.col.fecha + 1, filas.length, 1).setNumberFormat('dd/mm/yyyy');
  t.hoja.getRange(ultima + 1, t.col.monto + 1, filas.length, 1).setNumberFormat('#,##0.00');
  t.hoja.getRange(ultima + 1, 1, filas.length, t.ancho).setValues(matriz);
}

/** Si la categoría o el medio de pago no están en la hoja Categorías, los suma para que la planilla los acepte. */
function completarListas(planilla, f) {
  const hoja = planilla.getSheets().filter(function (h) { return normal(h.getName()) === 'categorias'; })[0];
  if (!hoja) return;
  const v = hoja.getRange(1, 1, Math.max(1, hoja.getLastRow()), Math.max(1, hoja.getLastColumn())).getValues();
  [['categoria', f.categoria], ['medio de pago', f.medio]].forEach(function (par) {
    const c = v[0].map(normal).indexOf(par[0]);
    const valor = String(par[1] == null ? '' : par[1]).trim();
    if (c < 0 || !valor) return;
    let ultima = 0;
    for (let i = 0; i < v.length; i++) {
      if (String(v[i][c]).trim() === valor) return;
      if (String(v[i][c]).trim() !== '') ultima = i;
    }
    hoja.getRange(ultima + 2, c + 1).setValue(comoTexto(valor));
  });
  SpreadsheetApp.flush();
}

function aplicar(planilla, op) {
  const t = abrir(planilla);
  const f = op.filas && op.filas[0];
  if (op.tipo === 'add') {
    agregar(planilla, t, [f]);
    return { agregadas: 1 };
  }
  if (op.tipo === 'missing') {
    // Agrega solo lo que la planilla no tiene; dos gastos iguales de verdad cuentan como dos.
    const hay = {};
    t.valores.slice(1).forEach(function (v) { const h = huella(leerFila(t, v)); hay[h] = (hay[h] || 0) + 1; });
    const faltan = (op.filas || []).filter(function (x) {
      const h = huella(x);
      if (hay[h]) { hay[h]--; return false; }
      return true;
    });
    agregar(planilla, t, faltan);
    return { agregadas: faltan.length };
  }
  const n = buscar(t, op.antes);
  if (n < 0) return { problema: nombre(op) + ': no encontré la fila en la planilla, corregila a mano' };
  if (op.tipo === 'update') { completarListas(planilla, f); escribir(t, n, f); return {}; }
  if (op.tipo === 'delete') { t.hoja.deleteRow(n); return {}; }
  throw new Error('No conozco esa operación');
}
