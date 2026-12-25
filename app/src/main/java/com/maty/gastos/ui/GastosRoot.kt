package com.maty.gastos.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.maty.gastos.data.Expense
import com.maty.gastos.data.Plan
import com.maty.gastos.data.SyncState
import com.maty.gastos.data.isZero
import com.maty.gastos.data.month
import com.maty.gastos.data.total
import com.maty.gastos.data.upcomingThisMonth
import com.maty.gastos.widget.GastosWidget
import java.time.LocalDate
import java.time.YearMonth

private const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

private val TITLES = listOf("Gastos", "Totales", "Suscripciones", "Metas de ahorro", "Cuotas")
private val TABS = listOf(
    "Gastos" to Icons.AutoMirrored.Filled.List,
    "Totales" to Icons.Filled.BarChart,
    "Suscrip." to Icons.Filled.Autorenew,
    "Ahorro" to Icons.Filled.Savings,
    "Cuotas" to Icons.Filled.CreditCard,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GastosRoot(vm: GastosViewModel) {
    val expenses by vm.expenses.collectAsStateWithLifecycle()
    val plan by vm.plan.collectAsStateWithLifecycle()
    val sync by vm.sync.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val today by vm.today.collectAsStateWithLifecycle()
    val loaded by vm.loaded.collectAsStateWithLifecycle()
    val screen by vm.screen.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        message?.let { m ->
            val r = snackbar.showSnackbar(
                m.text, actionLabel = if (m.undo != null) "Deshacer" else null,
                duration = if (m.undo != null || m.text.length > 60) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            vm.messageShown()
            if (r == SnackbarResult.ActionPerformed) m.undo?.invoke()
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFrom(uri)
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(XLSX_MIME)) { uri ->
        if (uri != null) vm.exportTo(uri)
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    // Hasta que no se leyó lo guardado no se puede cargar nada, para no pisarlo.
    if (!loaded) {
        Box(Modifier.fillMaxSize())
        return
    }

    val s = screen
    if (s != null) {
        BackHandler { vm.close() }
        when (s) {
            Screen.Quick -> QuickScreen(
                expenses, today, onSave = { tab = 0; vm.quickAdd(it) },
                onFull = { vm.open(Screen.ExpenseEditor(null, it)) }, onBack = vm::close,
            )
            is Screen.ExpenseEditor -> EditorScreen(s.expense, s.prefill, expenses, vm::save, vm::delete, vm::close)
            is Screen.SubscriptionEditor -> SubscriptionEditor(s.sub, expenses, today, vm::saveSubscription, vm::deleteSubscription, vm::close)
            is Screen.GoalEditor -> GoalEditor(plan.goals.firstOrNull { it.id == s.id }, vm::saveGoal, vm::deleteGoal, vm::removeMove, vm::close)
            is Screen.InstallmentEditor -> InstallmentEditor(s.plan, expenses, today, vm::saveInstallment, vm::deleteInstallment, vm::close)
            Screen.Sheet -> SheetScreen(
                sync, syncing, snackbar, vm::scriptCode, vm::connect, vm::sendMissing, vm::flush, vm::disconnect, vm::close,
            )
        }
        return
    }

    BackHandler(enabled = tab != 0) { tab = 0 }
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(TITLES[tab]) },
                actions = {
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Más opciones") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(if (sync.connected) "Planilla de Google" else "Conectar la planilla de Google") },
                                onClick = { menuOpen = false; vm.open(Screen.Sheet) },
                            )
                            if (GastosWidget.canPin(context)) DropdownMenuItem(
                                text = { Text("Poner el widget en el inicio") },
                                onClick = { menuOpen = false; GastosWidget.pin(context) },
                            )
                            DropdownMenuItem(
                                text = { Text("Importar Excel") },
                                onClick = { menuOpen = false; importLauncher.launch(arrayOf("*/*")) },
                            )
                            DropdownMenuItem(
                                text = { Text("Exportar a Excel") },
                                onClick = { menuOpen = false; exportLauncher.launch("Registro de gastos.xlsx") },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                TABS.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = tab == i, onClick = { tab = i },
                        icon = { Icon(icon, contentDescription = null) },
                        label = { Text(label, maxLines = 1) },
                    )
                }
            }
        },
        floatingActionButton = {
            val add: Pair<String, Screen>? = when (tab) {
                0 -> "Cargar gasto" to Screen.Quick
                2 -> "Agregar suscripción" to Screen.SubscriptionEditor(null)
                3 -> "Agregar meta" to Screen.GoalEditor(null)
                4 -> "Agregar compra en cuotas" to Screen.InstallmentEditor(null)
                else -> null
            }
            if (add != null) {
                FloatingActionButton(onClick = { vm.open(add.second) }) { Icon(Icons.Filled.Add, contentDescription = add.first) }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                0 -> ExpenseList(
                    expenses, plan, sync, today,
                    onOpen = { vm.open(Screen.ExpenseEditor(it)) },
                    onImport = { importLauncher.launch(arrayOf("*/*")) },
                    onSheet = { vm.open(Screen.Sheet) },
                )
                1 -> TotalsScreen(expenses)
                2 -> SubscriptionsScreen(plan.subscriptions, today, onOpen = { vm.open(Screen.SubscriptionEditor(it)) }, onRenew = vm::renew)
                3 -> SavingsScreen(plan.goals, today, onOpen = { vm.open(Screen.GoalEditor(it.id)) }, onMove = vm::addMove)
                else -> InstallmentsScreen(
                    plan.installments, today,
                    onOpen = { vm.open(Screen.InstallmentEditor(it)) }, onPay = vm::payNext, onPayMonth = vm::payMonth,
                )
            }
        }
    }
}

/** Lo gastado en el mes y lo que todavía falta pagar de cuotas y suscripciones. */
@Composable
private fun MonthCard(expenses: List<Expense>, plan: Plan, today: LocalDate) {
    val month = YearMonth.from(today)
    val spent = remember(expenses, month) { expenses.filter { it.month() == month }.total() }
    val upcoming = remember(plan, today) { plan.upcomingThisMonth(today) }
    Card(
        Modifier.fillMaxWidth().padding(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Gastaste en ${monthName(month)}", style = MaterialTheme.typography.bodyMedium)
            Text(formatMoney(spent), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            if (!upcoming.isZero) Text("Falta pagar ${formatMoney(upcoming)} de cuotas y suscripciones", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ExpenseList(
    expenses: List<Expense>,
    plan: Plan,
    sync: SyncState,
    today: LocalDate,
    onOpen: (Expense) -> Unit,
    onImport: () -> Unit,
    onSheet: () -> Unit,
) {
    if (expenses.isEmpty()) {
        EmptyState("Todavía no hay gastos", "Cargá el primero con el botón +, o importá el Excel de tu planilla \"Registro de gastos\".") {
            OutlinedButton(onClick = onImport) { Text("Importar Excel") }
        }
        return
    }
    val sorted = remember(expenses) { expenses.sortedWith(compareByDescending<Expense> { it.date }.thenByDescending { it.id }) }
    LazyColumn(Modifier.fillMaxSize()) {
        item(key = "mes") { MonthCard(expenses, plan, today) }
        if (sync.connected && (sync.ops.isNotEmpty() || sync.error.isNotEmpty())) item(key = "planilla") {
            Text(
                if (sync.ops.isEmpty()) "Un cambio no entró en la planilla. Tocá para ver"
                else if (sync.ops.size == 1) "1 cambio espera para ir a la planilla"
                else "${sync.ops.size} cambios esperan para ir a la planilla",
                style = MaterialTheme.typography.bodySmall,
                color = if (sync.error.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth().clickable(onClick = onSheet).padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        items(sorted, key = { it.id }) { e ->
            Row(
                Modifier.fillMaxWidth().clickable { onOpen(e) }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        e.description.ifBlank { e.category.ifBlank { "Sin descripción" } },
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOf(formatDate(e.date), e.category, e.paymentMethod).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    formatAmount(e.amount, e.currency),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
            HorizontalDivider()
        }
        item { Box(Modifier.padding(40.dp)) }
    }
}
