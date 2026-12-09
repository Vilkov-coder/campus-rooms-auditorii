package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.RoomFormUiState

private val QUICK_BUILDINGS = listOf(
    "Главный корпус",
    "Лабораторный корпус",
    "Корпус Б",
    "Гуманитарный корпус"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RoomFormScreen(
    state: RoomFormUiState,
    onBack: () -> Unit,
    onNameChanged: (String) -> Unit,
    onBuildingChanged: (String) -> Unit,
    onCapacityChanged: (String) -> Unit,
    onEquipmentChanged: (String) -> Unit,
    onSubmit: () -> Unit
) {
    BackHandler(onBack = onBack)

    val titleText = if (state.editingRoomId == null) {
        stringResource(R.string.form_create_title)
    } else {
        stringResource(R.string.form_edit_title)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("form_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                title = {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleLarge
                    )
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = "Черновик формы сохраняется автоматически при повороте экрана.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (state.errorBanner != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("room_form_error_banner")
                            ) {
                                Text(
                                    text = state.errorBanner,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        OutlinedTextField(
                            value = state.name,
                            onValueChange = onNameChanged,
                            label = { Text(stringResource(R.string.field_room_name)) },
                            placeholder = { Text("Ауд. 502 — Проектная студия") },
                            isError = state.fieldErrors.containsKey("name"),
                            supportingText = state.fieldErrors["name"]?.let { err -> { Text(err) } },
                            enabled = !state.isSubmitting,
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("room_name_input")
                        )

                        OutlinedTextField(
                            value = state.building,
                            onValueChange = onBuildingChanged,
                            label = { Text(stringResource(R.string.field_building)) },
                            isError = state.fieldErrors.containsKey("building"),
                            supportingText = state.fieldErrors["building"]?.let { err -> { Text(err) } },
                            enabled = !state.isSubmitting,
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("room_building_input")
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            QUICK_BUILDINGS.forEach { preset ->
                                FilterChip(
                                    selected = state.building == preset,
                                    onClick = { onBuildingChanged(preset) },
                                    enabled = !state.isSubmitting,
                                    label = { Text(preset) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }

                        OutlinedTextField(
                            value = state.capacity,
                            onValueChange = onCapacityChanged,
                            label = { Text(stringResource(R.string.field_capacity)) },
                            isError = state.fieldErrors.containsKey("capacity"),
                            supportingText = state.fieldErrors["capacity"]?.let { err -> { Text(err) } },
                            enabled = !state.isSubmitting,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("room_capacity_input")
                        )

                        OutlinedTextField(
                            value = state.equipment,
                            onValueChange = onEquipmentChanged,
                            label = { Text(stringResource(R.string.field_equipment)) },
                            placeholder = { Text("Проектор, маркерная доска, розетки") },
                            isError = state.fieldErrors.containsKey("equipment"),
                            supportingText = state.fieldErrors["equipment"]?.let { err -> { Text(err) } },
                            enabled = !state.isSubmitting,
                            minLines = 3,
                            maxLines = 5,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("room_equipment_input")
                        )

                        Button(
                            onClick = onSubmit,
                            enabled = !state.isSubmitting,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("room_save_button")
                        ) {
                            if (state.isSubmitting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.5.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(stringResource(R.string.action_saving))
                            } else {
                                Text(
                                    text = stringResource(R.string.action_save_room),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
