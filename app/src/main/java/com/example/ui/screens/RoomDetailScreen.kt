package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.data.model.Booking
import com.example.data.model.RoomDetail
import com.example.ui.CampusViewModel
import com.example.ui.RoomDetailUiState

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RoomDetailScreen(
    state: RoomDetailUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onShare: (RoomDetail) -> Unit,
    onEdit: (RoomDetail) -> Unit,
    onRequestDelete: () -> Unit,
    onDismissDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onToggleBookingForm: (Boolean) -> Unit,
    onBookingTitleChanged: (String) -> Unit,
    onBookingBookedByChanged: (String) -> Unit,
    onBookingDateChanged: (String) -> Unit,
    onBookingStartTimeChanged: (String) -> Unit,
    onBookingEndTimeChanged: (String) -> Unit,
    onBookingAttendeesChanged: (String) -> Unit,
    onSubmitBooking: () -> Unit
) {
    BackHandler(onBack = onBack)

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
                        modifier = Modifier.testTag("detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.detail_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                actions = {
                    state.room?.let { room ->
                        IconButton(
                            onClick = { onShare(room) },
                            modifier = Modifier.testTag("detail_share_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Share,
                                contentDescription = stringResource(R.string.action_share)
                            )
                        }
                    }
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
            when {
                state.isLoading && state.room == null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                state.errorMessage != null && state.room == null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 520.dp)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Button(
                            onClick = onRetry,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("detail_retry_button")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }

                state.room != null -> {
                    val room = state.room
                    val writeEnabled = !state.isOfflineSnapshot && !state.isDeleting

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 720.dp),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Offline Snapshot Banner
                        if (state.isOfflineSnapshot) {
                            item(key = "offline_banner") {
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    shape = RoundedCornerShape(16.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("detail_offline_banner")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.Top
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.CloudOff,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onTertiaryContainer
                                            )
                                            Text(
                                                text = stringResource(
                                                    R.string.detail_offline_banner_format,
                                                    state.syncedAtFormatted ?: "—"
                                                ),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = onRetry,
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("detail_retry_button")
                                        ) {
                                            Icon(Icons.Filled.Refresh, contentDescription = null)
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(stringResource(R.string.action_retry))
                                        }
                                    }
                                }
                            }
                        }

                        // Room Overview Card
                        item(key = "room_header") {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                shape = RoundedCornerShape(20.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Text(
                                        text = room.name,
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )

                                    DetailMetaRow(
                                        icon = Icons.Filled.Apartment,
                                        label = "Корпус",
                                        value = room.building
                                    )
                                    DetailMetaRow(
                                        icon = Icons.Filled.Groups,
                                        label = "Вместимость",
                                        value = stringResource(R.string.catalog_seats_format, room.capacity)
                                    )
                                    DetailMetaRow(
                                        icon = Icons.Filled.Build,
                                        label = "Оборудование",
                                        value = room.equipment.ifBlank { "Не указано" }
                                    )
                                    state.syncedAtFormatted?.let { ts ->
                                        Text(
                                            text = "Синхронизировано: $ts",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    // Adaptive action buttons row (wraps gracefully at large system font)
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        FilledTonalButton(
                                            onClick = { onShare(room) },
                                            modifier = Modifier.heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(R.string.action_share))
                                        }
                                        OutlinedButton(
                                            onClick = { onEdit(room) },
                                            enabled = writeEnabled,
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("detail_edit_button")
                                        ) {
                                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(R.string.action_edit))
                                        }
                                        OutlinedButton(
                                            onClick = onRequestDelete,
                                            enabled = writeEnabled,
                                            colors = ButtonDefaults.outlinedButtonColors(
                                                contentColor = MaterialTheme.colorScheme.error
                                            ),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("detail_delete_button")
                                        ) {
                                            Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(stringResource(R.string.action_delete))
                                        }
                                    }
                                }
                            }
                        }

                        // Success feedback notice after booking
                        if (state.bookingSuccessNotice != null) {
                            item(key = "booking_success") {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Text(
                                            text = state.bookingSuccessNotice,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }
                            }
                        }

                        // Domain Action: Book a Slot toggle & form
                        item(key = "booking_action_section") {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Button(
                                    onClick = { onToggleBookingForm(!state.showBookingForm) },
                                    enabled = writeEnabled,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .testTag("detail_book_toggle_button")
                                ) {
                                    Icon(Icons.Filled.CalendarMonth, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (state.showBookingForm) {
                                            "Скрыть форму бронирования"
                                        } else {
                                            stringResource(R.string.action_book_slot)
                                        }
                                    )
                                }

                                AnimatedVisibility(visible = state.showBookingForm && writeEnabled) {
                                    BookingFormCard(
                                        state = state,
                                        roomCapacity = room.capacity,
                                        onTitleChanged = onBookingTitleChanged,
                                        onBookedByChanged = onBookingBookedByChanged,
                                        onDateChanged = onBookingDateChanged,
                                        onStartTimeChanged = onBookingStartTimeChanged,
                                        onEndTimeChanged = onBookingEndTimeChanged,
                                        onAttendeesChanged = onBookingAttendeesChanged,
                                        onSubmit = onSubmitBooking
                                    )
                                }
                            }
                        }

                        // Related Bookings Header
                        item(key = "bookings_header") {
                            Text(
                                text = "${stringResource(R.string.detail_bookings_header)} (${room.bookings.size})",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }

                        if (room.bookings.isEmpty()) {
                            item(key = "empty_bookings") {
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.EventBusy,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = stringResource(R.string.detail_no_bookings),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        } else {
                            items(room.bookings, key = { it.id }) { booking ->
                                BookingSlotCard(booking = booking)
                            }
                        }

                        item { Spacer(modifier = Modifier.height(24.dp)) }
                    }
                }
            }
        }
    }

    if (state.showDeleteDialog) {
        AlertDialog(
            onDismissRequest = onDismissDelete,
            title = { Text(stringResource(R.string.delete_dialog_title)) },
            text = { Text(stringResource(R.string.delete_dialog_message)) },
            confirmButton = {
                Button(
                    onClick = onConfirmDelete,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("delete_confirm_button")
                ) {
                    Text(stringResource(R.string.delete_dialog_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDelete) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun DetailMetaRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(18.dp)
        )
        Column {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun BookingFormCard(
    state: RoomDetailUiState,
    roomCapacity: Int,
    onTitleChanged: (String) -> Unit,
    onBookedByChanged: (String) -> Unit,
    onDateChanged: (String) -> Unit,
    onStartTimeChanged: (String) -> Unit,
    onEndTimeChanged: (String) -> Unit,
    onAttendeesChanged: (String) -> Unit,
    onSubmit: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.booking_form_title),
                style = MaterialTheme.typography.titleMedium
            )

            if (state.bookingErrorBanner != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("booking_error_banner")
                ) {
                    Text(
                        text = state.bookingErrorBanner,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            OutlinedTextField(
                value = state.bookingTitle,
                onValueChange = onTitleChanged,
                label = { Text(stringResource(R.string.field_booking_title)) },
                isError = state.bookingFieldErrors.containsKey("title"),
                supportingText = state.bookingFieldErrors["title"]?.let { err -> { Text(err) } },
                enabled = !state.isSubmittingBooking,
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("booking_title_input")
            )

            OutlinedTextField(
                value = state.bookingBookedBy,
                onValueChange = onBookedByChanged,
                label = { Text(stringResource(R.string.field_booked_by)) },
                isError = state.bookingFieldErrors.containsKey("booked_by"),
                supportingText = state.bookingFieldErrors["booked_by"]?.let { err -> { Text(err) } },
                enabled = !state.isSubmittingBooking,
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("booking_booked_by_input")
            )

            OutlinedTextField(
                value = state.bookingDate,
                onValueChange = onDateChanged,
                label = { Text(stringResource(R.string.field_booking_date)) },
                placeholder = { Text("2026-12-17") },
                isError = state.bookingFieldErrors.containsKey("start_time"),
                enabled = !state.isSubmittingBooking,
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("booking_date_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = state.bookingStartTime,
                    onValueChange = onStartTimeChanged,
                    label = { Text(stringResource(R.string.field_start_time)) },
                    placeholder = { Text("10:00") },
                    isError = state.bookingFieldErrors.containsKey("start_time"),
                    supportingText = state.bookingFieldErrors["start_time"]?.let { err -> { Text(err) } },
                    enabled = !state.isSubmittingBooking,
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("booking_start_input")
                )
                OutlinedTextField(
                    value = state.bookingEndTime,
                    onValueChange = onEndTimeChanged,
                    label = { Text(stringResource(R.string.field_end_time)) },
                    placeholder = { Text("11:30") },
                    isError = state.bookingFieldErrors.containsKey("end_time"),
                    supportingText = state.bookingFieldErrors["end_time"]?.let { err -> { Text(err) } },
                    enabled = !state.isSubmittingBooking,
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("booking_end_input")
                )
            }

            OutlinedTextField(
                value = state.bookingAttendees,
                onValueChange = onAttendeesChanged,
                label = { Text("${stringResource(R.string.field_attendees)} (макс. $roomCapacity)") },
                isError = state.bookingFieldErrors.containsKey("attendees_count"),
                supportingText = state.bookingFieldErrors["attendees_count"]?.let { err -> { Text(err) } },
                enabled = !state.isSubmittingBooking,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("booking_attendees_input")
            )

            Button(
                onClick = onSubmit,
                enabled = !state.isSubmittingBooking,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("booking_submit_button")
            ) {
                if (state.isSubmittingBooking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Проверка и запись…")
                } else {
                    Text(stringResource(R.string.action_submit_booking))
                }
            }
        }
    }
}

@Composable
private fun BookingSlotCard(booking: Booking) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("booking_card_${booking.id}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = CampusViewModel.formatSlotDisplay(booking.startTime, booking.endTime),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Text(
                text = booking.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = booking.bookedBy,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Groups,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "${booking.attendeesCount} чел.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
