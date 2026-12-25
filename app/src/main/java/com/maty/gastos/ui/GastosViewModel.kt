package com.maty.gastos.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.maty.gastos.data.Expense
import com.maty.gastos.data.ExpenseStore
import com.maty.gastos.data.InstallmentPlan
import com.maty.gastos.data.OpType
import com.maty.gastos.data.Plan
import com.maty.gastos.data.PlanStore
import com.maty.gastos.data.SavingMove
import com.maty.gastos.data.SavingsGoal
import com.maty.gastos.data.SheetClient
import com.maty.gastos.data.SheetException
import com.maty.gastos.data.Subscription
import com.maty.gastos.data.SyncOp
import com.maty.gastos.data.SyncState
import com.maty.gastos.data.SyncStore
import com.maty.gastos.data.XlsxException
import com.maty.gastos.data.XlsxReader
import com.maty.gastos.data.XlsxWriter
import com.maty.gastos.data.advanced
import com.maty.gastos.data.cleanScriptUrl
import com.maty.gastos.data.dueByMonth
import com.maty.gastos.data.finished
import com.maty.gastos.data.nextExpense
import com.maty.gastos.data.processAutoRenewals
import com.maty.gastos.data.randomToken
import com.maty.gastos.data.toExpense
import com.maty.gastos.widget.GastosWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

/** Pantallas que se abren encima de las pestañas. Los null son para crear algo nuevo. */
sealed interface Screen {
    data object Quick : Screen
    data class ExpenseEditor(val expense: Expense?, val prefill: Expense? = null) : Screen
    data class SubscriptionEditor(val sub: Subscription?) : Screen
    data class GoalEditor(val id: Long?) : Screen
    data class InstallmentEditor(val plan: InstallmentPlan?) : Screen
    data object Sheet : Screen
}

class UiMessage(val text: String, val undo: (() -> Unit)? = null)

/** Lo que se guarda sigue aunque se cierre la pantalla. */
private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private val saveLock = Mutex()
private val syncLock = Mutex()

class GastosViewModel(app: Application) : AndroidViewModel(app) {
    private val store = ExpenseStore(File(app.filesDir, "gastos.json"))
    private val planStore = PlanStore(File(app.filesDir, "plan.json"))
    // En noBackupFilesDir: la clave de la planilla no sale del teléfono.
    private val syncStore = SyncStore(File(app.noBackupFilesDir, "planilla.json"))

    private val _expenses = MutableStateFlow<List<Expense>>(emptyList())
    val expenses: StateFlow<List<Expense>> = _expenses.asStateFlow()

    private val _plan = MutableStateFlow(Plan())
    val plan: StateFlow<Plan> = _plan.asStateFlow()

    private val _sync = MutableStateFlow(SyncState())
    val sync: StateFlow<SyncState> = _sync.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()

    private val _screen = MutableStateFlow<Screen?>(null)
    val screen: StateFlow<Screen?> = _screen.asStateFlow()

    private val _today = MutableStateFlow(LocalDate.now())
    val today: StateFlow<LocalDate> = _today.asStateFlow()

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                // Si la app se cerró recién, espera a que termine de guardar.
                saveLock.withLock {
                    _expenses.value = store.load()
                    _plan.value = planStore.load()
                    _sync.value = syncStore.load()
                }
            }
            _loaded.value = true
            onResume()
        }
    }

    /** Al volver a la app puede ser otro día: se cargan las renovaciones automáticas y se manda lo pendiente. */
    fun onResume() {
        _today.value = LocalDate.now()
        if (!_loaded.value) return
        val (subs, created) = processAutoRenewals(_plan.value.subscriptions, _today.value)
        if (created.isNotEmpty()) {
            setPlan(_plan.value.copy(subscriptions = subs))
            addAll(created)
            say(if (created.size == 1) "Cargué la renovación de ${created[0].description}" else "Cargué ${created.size} renovaciones")
        }
        flush()
    }

    fun messageShown() { _message.value = null }
    private fun say(text: String, undo: (() -> Unit)? = null) { _message.value = UiMessage(text, undo) }
    fun open(screen: Screen) { _screen.value = screen }
    fun close() { _screen.value = null }

    // ---------- Guardado ----------

    private fun setExpenses(list: List<Expense>) {
        _expenses.value = list
        appScope.launch {
            saveLock.withLock { store.save(_expenses.value) }
            GastosWidget.refresh(getApplication<Application>())
        }
    }

    private fun setPlan(plan: Plan) {
        _plan.value = plan
        appScope.launch { saveLock.withLock { planStore.save(_plan.value) } }
    }

    private suspend fun setSync(change: (SyncState) -> SyncState) {
        _sync.update(change)
        saveLock.withLock { syncStore.save(_sync.value) }
    }

    // ---------- Gastos ----------

    private fun nextId(): Long = (_expenses.value.maxOfOrNull { it.id } ?: 0L) + 1

    /** Suma gastos nuevos (en el teléfono y en la planilla) y devuelve sus ids. */
    private fun addAll(list: List<Expense>): Set<Long> {
        var id = nextId()
        val added = list.map { it.copy(id = id++) }
        setExpenses(_expenses.value + added)
        enqueue(added.map { SyncOp(randomToken(4), OpType.ADD, listOf(it)) })
        return added.map { it.id }.toSet()
    }

    private fun removeAll(ids: Set<Long>) {
        val gone = _expenses.value.filter { it.id in ids }
        setExpenses(_expenses.value.filterNot { it.id in ids })
        enqueue(gone.map { SyncOp(randomToken(4), OpType.DELETE, emptyList(), it) })
    }

    fun quickAdd(expense: Expense) {
        val ids = addAll(listOf(expense))
        close()
        say("Guardado: ${expense.description.ifBlank { expense.category }}, ${formatAmount(expense.amount, expense.currency)}") { removeAll(ids) }
    }

    fun save(expense: Expense) {
        if (expense.id == 0L) {
            addAll(listOf(expense))
        } else {
            val old = _expenses.value.firstOrNull { it.id == expense.id }
            setExpenses(_expenses.value.map { if (it.id == expense.id) expense else it })
            if (old != null && old != expense) enqueue(listOf(SyncOp(randomToken(4), OpType.UPDATE, listOf(expense), old)))
        }
        close()
    }

    fun delete(expense: Expense) {
        removeAll(setOf(expense.id))
        close()
    }

    // ---------- Suscripciones ----------

    private fun <T> List<T>.put(item: T, id: (T) -> Long): List<T> =
        if (any { id(it) == id(item) }) map { if (id(it) == id(item)) item else it } else this + item

    fun saveSubscription(sub: Subscription) {
        val p = _plan.value
        val s = if (sub.id == 0L) sub.copy(id = p.nextId()) else sub
        setPlan(p.copy(subscriptions = p.subscriptions.put(s) { it.id }))
        close()
        onResume()
    }

    fun deleteSubscription(sub: Subscription) {
        setPlan(_plan.value.copy(subscriptions = _plan.value.subscriptions.filterNot { it.id == sub.id }))
        close()
    }

    /** Pasa la suscripción a su próxima fecha, cargando o no el gasto de la que se renovó. */
    fun renew(sub: Subscription, addExpense: Boolean) {
        fun replace(s: Subscription) = setPlan(_plan.value.copy(subscriptions = _plan.value.subscriptions.map { if (it.id == s.id) s else it }))
        val ids = if (addExpense) addAll(listOf(sub.toExpense())) else emptySet()
        replace(sub.advanced())
        say(if (addExpense) "Cargué ${sub.name}" else "Salteé la renovación de ${sub.name}") {
            if (ids.isNotEmpty()) removeAll(ids)
            replace(sub)
        }
    }

    // ---------- Ahorro ----------

    fun saveGoal(goal: SavingsGoal) {
        val p = _plan.value
        val g = if (goal.id == 0L) goal.copy(id = p.nextId()) else goal
        setPlan(p.copy(goals = p.goals.put(g) { it.id }))
        close()
    }

    fun deleteGoal(goal: SavingsGoal) {
        setPlan(_plan.value.copy(goals = _plan.value.goals.filterNot { it.id == goal.id }))
        close()
    }

    private fun setMoves(id: Long, change: (List<SavingMove>) -> List<SavingMove>) =
        setPlan(_plan.value.copy(goals = _plan.value.goals.map { if (it.id == id) it.copy(moves = change(it.moves)) else it }))

    fun addMove(goal: SavingsGoal, amount: BigDecimal, asExpense: Boolean) {
        val move = SavingMove(_today.value, amount)
        setMoves(goal.id) { it + move }
        val ids = if (asExpense) addAll(
            listOf(Expense(0, _today.value, goal.name, "Ahorro e inversión", amount, goal.currency, "", "")),
        ) else emptySet()
        say("${if (amount.signum() > 0) "Aporte" else "Retiro"} de ${formatAmount(amount.abs(), goal.currency)} anotado") {
            setMoves(goal.id) { it - move }
            if (ids.isNotEmpty()) removeAll(ids)
        }
    }

    fun removeMove(goal: SavingsGoal, move: SavingMove) = setMoves(goal.id) { it - move }

    // ---------- Cuotas ----------

    fun saveInstallment(plan: InstallmentPlan) {
        val p = _plan.value
        val i = if (plan.id == 0L) plan.copy(id = p.nextId()) else plan
        setPlan(p.copy(installments = p.installments.put(i) { it.id }))
        close()
    }

    fun deleteInstallment(plan: InstallmentPlan) {
        setPlan(_plan.value.copy(installments = _plan.value.installments.filterNot { it.id == plan.id }))
        close()
    }

    /** Marca pagadas [counts] cuotas de cada compra (por id) y las carga como gastos de hoy. */
    private fun pay(counts: Map<Long, Int>) {
        val created = ArrayList<Expense>()
        val updated = _plan.value.installments.map { plan ->
            var p = plan
            repeat(counts[plan.id] ?: 0) {
                if (!p.finished) { created.add(p.nextExpense(_today.value)); p = p.copy(paid = p.paid + 1) }
            }
            p
        }
        if (created.isEmpty()) return
        setPlan(_plan.value.copy(installments = updated))
        val ids = addAll(created)
        say(if (created.size == 1) "Pagada: ${created[0].description}" else "Pagadas ${created.size} cuotas") {
            removeAll(ids)
            setPlan(_plan.value.copy(installments = _plan.value.installments.map { it.copy(paid = (it.paid - (counts[it.id] ?: 0)).coerceAtLeast(0)) }))
        }
    }

    fun payNext(plan: InstallmentPlan) = pay(mapOf(plan.id to 1))

    fun payMonth() {
        val due = _plan.value.installments.dueByMonth(YearMonth.from(_today.value)).firstOrNull()?.items.orEmpty()
        pay(due.groupingBy { it.plan.id }.eachCount())
    }

    // ---------- Planilla de Google ----------

    /** El código para pegar en la planilla, con la clave de este teléfono. */
    fun scriptCode(): String {
        var key = _sync.value.key
        if (key.isEmpty()) {
            key = randomToken(16)
            _sync.update { it.copy(key = key) }
            appScope.launch { setSync { it } }
        }
        return getApplication<Application>().assets.open("planilla.gs").use { it.readBytes().toString(Charsets.UTF_8) }
            .replace("__CLAVE__", key)
    }

    fun connect(rawUrl: String) {
        val url = cleanScriptUrl(rawUrl)
        if (url == null) {
            say("Esa no es la dirección. Tiene que empezar con https://script.google.com y terminar en /exec")
            return
        }
        if (_syncing.value) return
        _syncing.value = true
        appScope.launch {
            try {
                SheetClient().send(url, _sync.value.key, emptyList())
                setSync { it.copy(url = url, error = "", lastOk = System.currentTimeMillis()) }
                say("Listo, la planilla quedó conectada")
            } catch (e: SheetException) {
                say(e.message ?: "No pude conectar")
            } finally {
                _syncing.value = false
            }
        }
    }

    fun disconnect() { appScope.launch { setSync { it.copy(url = "", ops = emptyList(), error = "", lastOk = 0) } } }

    /** Manda todos los gastos; la planilla agrega solo los que no tiene. */
    fun sendMissing() {
        val rows = _expenses.value.sortedWith(compareBy<Expense> { it.date }.thenBy { it.id })
        if (rows.isEmpty()) { say("Todavía no hay gastos para mandar"); return }
        // Va al final de la cola: para entonces lo pendiente ya está en la planilla y no se repite.
        enqueue(listOf(SyncOp(randomToken(4), OpType.MISSING, rows)))
    }

    private fun enqueue(ops: List<SyncOp>) {
        if (!_sync.value.connected || ops.isEmpty()) return
        // En el acto, para que el orden de los cambios sea el orden en que se hicieron.
        _sync.update { it.copy(ops = it.ops + ops) }
        appScope.launch { setSync { it } }
        flush()
    }

    fun flush() {
        if (!_sync.value.connected || _sync.value.ops.isEmpty()) return
        appScope.launch {
            syncLock.withLock {
                try {
                    while (true) {
                        val s = _sync.value
                        val batch = s.ops.take(20)
                        if (!s.connected || batch.isEmpty()) break
                        _syncing.value = true
                        val reply = SheetClient().send(s.url, s.key, batch)
                        val sent = batch.map { it.id }.toSet()
                        setSync { it.copy(ops = it.ops.filterNot { o -> o.id in sent }, error = reply.problems.joinToString("\n"), lastOk = System.currentTimeMillis()) }
                        if (batch.any { it.type == OpType.MISSING }) say(
                            if (reply.added == 0) "La planilla ya tenía todos los gastos" else "Agregué ${reply.added} gastos a la planilla",
                        )
                    }
                } catch (e: SheetException) {
                    setSync { it.copy(error = e.message.orEmpty()) }
                } finally {
                    _syncing.value = false
                }
            }
        }
    }

    // ---------- Excel ----------

    /**
     * Suma lo que trae el Excel a lo que ya hay. Un gasto idéntico a uno existente se salta
     * (así importar dos veces el mismo archivo no duplica nada), pero dos iguales dentro del
     * mismo archivo se respetan.
     */
    fun importFrom(uri: Uri) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openInputStream(uri)!!.use { XlsxReader.read(it) }
                }
            }
            val r = result.getOrElse {
                say((it as? XlsxException)?.message ?: "No pude abrir el archivo.")
                return@launch
            }
            fun key(e: Expense) = listOf(e.date, e.description, e.category, e.amount.stripTrailingZeros(), e.currency, e.paymentMethod, e.notes)
            val existing = HashMap<List<Any>, Int>()
            _expenses.value.forEach { existing.merge(key(it), 1, Int::plus) }
            var id = nextId()
            val added = ArrayList<Expense>()
            var duplicates = 0
            for (e in r.expenses) {
                val k = key(e)
                val n = existing[k] ?: 0
                if (n > 0) { existing[k] = n - 1; duplicates++ } else added.add(e.copy(id = id++))
            }
            if (added.isNotEmpty()) setExpenses(_expenses.value + added)
            say(buildString {
                append("Importados ${added.size} gastos")
                if (duplicates > 0) append(", $duplicates ya estaban")
                if (r.problems.isNotEmpty()) {
                    append(". No pude leer ${r.problems.size} filas: ")
                    append(r.problems.take(3).joinToString("; "))
                    if (r.problems.size > 3) append("…")
                }
            })
        }
    }

    fun exportTo(uri: Uri) {
        val snapshot = _expenses.value
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { XlsxWriter.write(snapshot, it) }
                }.isSuccess
            }
            say(if (ok) "Exportados ${snapshot.size} gastos a Excel" else "No pude guardar el archivo.")
        }
    }
}
