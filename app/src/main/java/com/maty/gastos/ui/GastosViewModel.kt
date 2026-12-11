package com.maty.gastos.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.maty.gastos.data.Expense
import com.maty.gastos.data.ExpenseStore
import com.maty.gastos.data.XlsxException
import com.maty.gastos.data.XlsxReader
import com.maty.gastos.data.XlsxWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Qué se está editando: un gasto existente, o null para uno nuevo. */
data class EditorState(val expense: Expense?)

class GastosViewModel(app: Application) : AndroidViewModel(app) {
    private val store = ExpenseStore(File(app.filesDir, "gastos.json"))
    private val saveLock = Mutex()

    private val _expenses = MutableStateFlow<List<Expense>>(emptyList())
    val expenses: StateFlow<List<Expense>> = _expenses.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _editor = MutableStateFlow<EditorState?>(null)
    val editor: StateFlow<EditorState?> = _editor.asStateFlow()

    init {
        viewModelScope.launch {
            _expenses.value = withContext(Dispatchers.IO) { store.load() }
            _loaded.value = true
        }
    }

    fun messageShown() { _message.value = null }
    fun openEditor(expense: Expense?) { _editor.value = EditorState(expense) }
    fun closeEditor() { _editor.value = null }

    private fun persist(list: List<Expense>) {
        _expenses.value = list
        viewModelScope.launch(Dispatchers.IO) { saveLock.withLock { store.save(list) } }
    }

    private fun nextId(): Long = (_expenses.value.maxOfOrNull { it.id } ?: 0L) + 1

    fun save(expense: Expense) {
        val list = _expenses.value
        persist(
            if (expense.id == 0L) list + expense.copy(id = nextId())
            else list.map { if (it.id == expense.id) expense else it },
        )
        closeEditor()
    }

    fun delete(expense: Expense) {
        persist(_expenses.value.filterNot { it.id == expense.id })
        closeEditor()
    }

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
                _message.value = (it as? XlsxException)?.message ?: "No pude abrir el archivo."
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
            if (added.isNotEmpty()) persist(_expenses.value + added)
            _message.value = buildString {
                append("Importados ${added.size} gastos")
                if (duplicates > 0) append(", $duplicates ya estaban")
                if (r.problems.isNotEmpty()) {
                    append(". No pude leer ${r.problems.size} filas: ")
                    append(r.problems.take(3).joinToString("; "))
                    if (r.problems.size > 3) append("…")
                }
            }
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
            _message.value = if (ok) "Exportados ${snapshot.size} gastos a Excel" else "No pude guardar el archivo."
        }
    }
}
