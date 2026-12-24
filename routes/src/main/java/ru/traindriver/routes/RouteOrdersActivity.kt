package ru.traindriver.routes

import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import ru.traindriver.routes.route.ChoiceList
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.OrderItem
import ru.traindriver.routes.route.RouteDraftStore

/** Раздел 5 "Приказы": номер, на что дан и за чьей подписью; подписей у приказа бывает несколько. */
class RouteOrdersActivity : KeypadEntryActivity() {

    private class OrderRow(val number: EditText, val subject: ChoiceButton, val names: MutableList<EditText> = mutableListOf()) {
        fun order() = OrderItem(
            number.text.toString(), subject.value, names.map { it.text.toString().trim() }.filter { it.isNotEmpty() }
        )
    }

    private val rows = mutableListOf<OrderRow>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_orders)

        val draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        val notes = findViewById<EditText>(R.id.roNotesInput).apply { setText(draft.notes) }
        draft.orders.ifEmpty { listOf(OrderItem()) }.forEach { addRow(it) }
        rebindKeypad()

        findViewById<Button>(R.id.roAddButton).setOnClickListener {
            addRow(OrderItem())
            rebindKeypad()
        }
        findViewById<Button>(R.id.roDoneButton).setOnClickListener { finish() }
        autosave { current ->
            current.copy(orders = rows.map { it.order() }.filter { it != OrderItem() }, notes = notes.text.toString())
        }
    }

    private fun addRow(saved: OrderItem) {
        val container = findViewById<LinearLayout>(R.id.roContainer)
        val root = LayoutInflater.from(this).inflate(R.layout.row_order, container, false)
        container.addView(root)
        val row = OrderRow(
            root.findViewById<EditText>(R.id.orderNumber).apply { setText(saved.number) },
            ChoiceButton(root.findViewById(R.id.orderSubject), ChoiceList.ORDER_SUBJECTS, saved.subject, "На что")
        )
        val names = root.findViewById<LinearLayout>(R.id.orderConfirmersContainer)
        saved.confirmers.ifEmpty { listOf("") }.forEach { addName(names, row, it) }
        root.findViewById<Button>(R.id.orderAddConfirmerButton).setOnClickListener { addName(names, row, "").requestFocus() }
        root.findViewById<Button>(R.id.orderRemoveButton).setOnClickListener {
            container.removeView(root)
            rows.remove(row)
            rebindKeypad()
        }
        rows.add(row)
    }

    private fun addName(container: LinearLayout, row: OrderRow, saved: String): EditText {
        val root = LayoutInflater.from(this).inflate(R.layout.row_order_confirmer, container, false)
        container.addView(root)
        val name = root.findViewById<EditText>(R.id.ocName).apply { setText(saved) }
        root.findViewById<Button>(R.id.ocRemoveButton).setOnClickListener {
            container.removeView(root)
            row.names.remove(name)
        }
        row.names.add(name)
        return name
    }

    private fun rebindKeypad() = bindKeypad(rows.map { InputSpec(it.number, 6) })
}
