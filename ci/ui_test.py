"""Recorre la app en un emulador con adb: actualiza desde la versión 1.0 y prueba cada pantalla."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

OLD, NEW, OUT = sys.argv[1], sys.argv[2], Path(sys.argv[3])
OUT.mkdir(parents=True, exist_ok=True)
PKG = "com.maty.gastos"
ACT = f"{PKG}/.MainActivity"
shots = 0


def adb(*a, check=True):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=120)
    if check and r.returncode:
        raise RuntimeError(f"adb {a}: {r.stderr.decode()[:400]} {r.stdout.decode()[:400]}")
    return r.stdout


def sh(cmd, check=True):
    return adb("shell", cmd, check=check).decode(errors="replace")


def nodes():
    for _ in range(4):
        sh("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml", check=False)
        raw = adb("exec-out", "cat", "/sdcard/ui.xml", check=False)
        try:
            root = ET.fromstring(raw)
        except ET.ParseError:
            time.sleep(1)
            continue
        out = []
        for n in root.iter("node"):
            b = list(map(int, re.findall(r"-?\d+", n.get("bounds"))))
            out.append((n.get("text") or "", n.get("content-desc") or "", b, n.get("class")))
        return out
    return []


def find(text, exact=True, last=False):
    hit = [n for n in nodes() if (text in (n[0], n[1]) if exact else (text in n[0] or text in n[1]))]
    return (hit[-1] if last else hit[0]) if hit else None


def wait(text, exact=False, timeout=25, last=False):
    end = time.time() + timeout
    while time.time() < end:
        n = find(text, exact, last)
        if n:
            return n
        time.sleep(0.5)
    shot("ERROR")
    raise AssertionError(f"No apareció: {text!r}. En pantalla: {[n[0] or n[1] for n in nodes() if n[0] or n[1]]}")


def gone(text):
    time.sleep(1)
    assert not find(text, exact=False), f"Sigue en pantalla: {text!r}"


def tap(text, exact=True, last=False):
    b = wait(text, exact, last=last)[2]
    sh(f"input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}")
    time.sleep(0.8)


def write(label, value):
    tap(label)
    sh("input text '" + value.replace(" ", "%s") + "'")
    time.sleep(0.5)


def hide_keyboard():
    if "mInputShown=true" in sh("dumpsys input_method | grep mInputShown", check=False):
        sh("input keyevent 4")
        time.sleep(0.8)


def shot(name):
    global shots
    shots += 1
    (OUT / f"{shots:02d}-{name}.png").write_bytes(adb("exec-out", "screencap", "-p"))


def step(name):
    print("==", name, flush=True)


def main():
    adb("root", check=False)
    time.sleep(3)
    adb("wait-for-device")
    sh("settings put global auto_time 0; settings put secure show_ime_with_hard_keyboard 1", check=False)
    # Fecha fija, para que las pruebas no dependan del día en que corren.
    sh("setprop persist.sys.timezone America/Argentina/Buenos_Aires; date 121015002026.00", check=False)

    step("versión 1.0: cargar un gasto")
    adb("install", OLD)
    sh(f"am start -W -n {ACT}")
    tap("Cargar gasto")
    write("Descripción", "Pan viejo")
    write("Categoría", "Supermercado")
    write("Monto", "1500")
    hide_keyboard()
    tap("Guardar")
    wait("Pan viejo")

    step("actualizar encima sin perder datos")
    adb("install", "-r", NEW)
    sh(f"am start -W -n {ACT}")
    wait("Pan viejo")
    wait("Gastaste en diciembre")
    wait("$ 1.500,00")
    shot("gastos-actualizada")

    step("carga rápida, deshacer y repetir")
    sh(f"am start -W -n {ACT} -a {PKG}.action.QUICK_ADD")
    tap("Supermercado")
    wait("Primero poné el monto")
    for k in ("2", "5", "000"):
        tap(k)
    wait("$ 25.000")
    shot("carga-rapida")
    tap("Transporte")
    wait("Guardado: Transporte")
    shot("guardado")
    tap("Deshacer")
    gone("$ 25.000,00")
    for _ in range(2):
        tap("Cargar gasto")
        write("¿Qué fue? (opcional)", "SUBE")
        hide_keyboard()
        for k in ("3", "000"):
            tap(k)
        tap("Transporte")
        wait("Guardado: SUBE")
    tap("Cargar gasto")
    wait("Repetir con un toque")
    shot("carga-rapida-repetir")
    tap("SUBE ·", exact=False)
    wait("$ 10.500,00")
    tap("Totales")
    wait("$ 9.000,00")
    shot("totales")

    step("suscripciones")
    tap("Suscrip.")
    wait("Todavía no hay suscripciones")
    tap("Agregar suscripción")
    write("Nombre", "Netflix")
    write("Monto", "6000")
    hide_keyboard()
    shot("suscripcion-nueva")
    tap("Guardar")
    wait("Se renueva en 31 días")
    tap("Agregar suscripción")
    write("Nombre", "Nube")
    write("Monto", "24")
    hide_keyboard()
    tap("USD")
    tap("Anual") if find("Anual") else (sh("input swipe 900 900 200 900"), tap("Anual"))
    tap("Guardar")
    wait("$ 6.000,00 y US$ 2,00")
    shot("suscripciones")

    step("metas de ahorro")
    tap("Ahorro")
    tap("Agregar meta")
    write("¿Para qué ahorrás?", "Viaje")
    write("Cuánto necesitás", "100000")
    hide_keyboard()
    tap("Guardar")
    wait("Te faltan $ 100.000,00")
    tap("Anotar aporte")
    write("Monto en pesos", "25000")
    hide_keyboard()
    shot("aporte")
    tap("Anotar")
    wait("25%")
    wait("Te faltan $ 75.000,00")
    wait("llegás en marzo de 2027")
    shot("ahorro")

    step("cuotas")
    tap("Cuotas")
    tap("Agregar compra en cuotas")
    write("¿Qué compraste?", "Heladera")
    write("Total", "120000")
    write("Cuotas", "12")
    hide_keyboard()
    wait("Cada cuota es de $ 10.000,00")
    write("Categoría", "Vivienda")
    hide_keyboard()
    shot("cuotas-nueva")
    tap("Guardar")
    wait("Enero 2027")
    wait("Entre todas las cuotas debés $ 120.000,00")
    shot("cuotas")

    step("un mes después: renovación y cuota del mes")
    sh("date 011215002027.00", check=False)
    sh("input keyevent 3")
    sh(f"am start -W -n {ACT}")
    wait("Te queda por pagar en enero")
    tap("Ya pagué la cuota del mes")
    wait("Pagada: Heladera (cuota 1/12)")
    wait("Entre todas las cuotas debés $ 110.000,00")
    tap("Suscrip.")
    wait("Netflix se renovó")
    shot("renovacion")
    tap("Cargar gasto")
    wait("Se renueva en 29 días")
    tap("Gastos")
    wait("Heladera (cuota 1/12)")
    wait("Netflix")
    wait("$ 16.000,00")
    shot("gastos-enero")

    step("cerrar y abrir: todo sigue guardado")
    sh(f"am force-stop {PKG}")
    sh(f"am start -W -n {ACT}")
    wait("Heladera (cuota 1/12)")
    wait("Pan viejo")
    tap("Ahorro")
    wait("Te faltan $ 75.000,00")
    tap("Gastos")

    step("exportar e importar el Excel")
    tap("Más opciones")
    tap("Exportar a Excel")
    (tap("SAVE") if find("SAVE") else tap("Save"))
    wait("Exportados 6 gastos a Excel")
    tap("Más opciones")
    tap("Importar Excel")
    time.sleep(2)
    tap("Registro de gastos.xlsx", last=True)
    wait("Importados 0 gastos, 6 ya estaban")

    step("pantalla de la planilla")
    time.sleep(5)
    tap("Más opciones")
    tap("Conectar la planilla de Google")
    shot("planilla")
    tap("Copiar el código")
    wait("Copiado")
    sh("input swipe 500 1700 500 500")
    write("URL de la aplicación web", "https://ejemplo.com/exec")
    hide_keyboard()
    tap("Conectar")
    wait("Esa no es la dirección")
    shot("planilla-url")
    sh("input keyevent 4")

    step("modo oscuro")
    sh("cmd uimode night yes")
    time.sleep(2)
    wait("Gastaste en enero")
    shot("oscuro")
    tap("Cuotas")
    wait("Los próximos meses")
    shot("oscuro-cuotas")
    sh("cmd uimode night no")
    time.sleep(2)
    tap("Gastos")

    step("widget")
    tap("Más opciones")
    tap("Poner el widget en el inicio")
    time.sleep(3)
    shot("widget-pedido")
    for label in ("Add to home screen", "ADD TO HOME SCREEN", "Add automatically", "ADD AUTOMATICALLY", "Add"):
        if find(label):
            tap(label)
            break
    time.sleep(2)
    sh("input keyevent 3")
    time.sleep(3)
    if not find("Gastaste en", exact=False):
        sh("input swipe 900 1000 150 1000 200")
        time.sleep(2)
    wait("$ 16.000,00")
    shot("widget")
    tap("+") if find("+") else tap("Cargar gasto")
    wait("Poné el monto y tocá la categoría")

    log = adb("logcat", "-d", "-b", "crash").decode(errors="replace")
    assert PKG not in log, log[-3000:]
    print("TODO BIEN")


if __name__ == "__main__":
    try:
        main()
    except Exception as e:
        print("FALLÓ:", e, flush=True)
        try:
            shot("FALLO")
            print(adb("logcat", "-d", "-b", "crash").decode(errors="replace")[-4000:])
        finally:
            sys.exit(1)
