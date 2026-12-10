package com.example.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.RoomDetail
import com.example.data.repository.AuthSessionState
import com.example.ui.screens.CatalogScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.RoomDetailScreen
import com.example.ui.screens.RoomFormScreen

@Composable
fun CampusApp(
    viewModel: CampusViewModel,
    onShareRoom: ((RoomDetail, String) -> Unit)? = null
) {
    val context = LocalContext.current
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val baseUrl by viewModel.baseUrl.collectAsStateWithLifecycle()
    val route by viewModel.route.collectAsStateWithLifecycle()
    val loginState by viewModel.loginState.collectAsStateWithLifecycle()
    val catalogState by viewModel.catalogState.collectAsStateWithLifecycle()
    val detailState by viewModel.detailState.collectAsStateWithLifecycle()
    val formState by viewModel.formState.collectAsStateWithLifecycle()

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        when (val auth = authState) {
            AuthSessionState.Checking -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = stringResource(R.string.checking_session),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            AuthSessionState.Unauthenticated -> {
                LoginScreen(
                    state = loginState,
                    currentBaseUrl = baseUrl,
                    onLoginChanged = viewModel::onLoginChanged,
                    onPasswordChanged = viewModel::onPasswordChanged,
                    onServerUrlChanged = viewModel::onServerUrlChanged,
                    onSaveServerUrl = { viewModel.saveServerUrl() },
                    onSubmitLogin = viewModel::submitLogin
                )
            }

            is AuthSessionState.Authenticated -> {
                when (route) {
                    ScreenRoute.Catalog -> {
                        CatalogScreen(
                            user = auth.user,
                            currentBaseUrl = baseUrl,
                            state = catalogState,
                            onSearchChanged = viewModel::onSearchQueryChanged,
                            onBuildingSelected = viewModel::onBuildingFilterSelected,
                            onMinCapacitySelected = viewModel::onMinCapacitySelected,
                            onRefresh = viewModel::refreshCatalog,
                            onLoadMore = viewModel::loadNextPage,
                            onRoomClick = viewModel::openRoomDetail,
                            onAddRoomClick = viewModel::openCreateRoomForm,
                            onSaveServerUrl = { url -> viewModel.saveServerUrl(url) },
                            onLogoutClick = viewModel::logout
                        )
                    }

                    is ScreenRoute.Detail -> {
                        RoomDetailScreen(
                            state = detailState,
                            onBack = viewModel::navigateBack,
                            onRetry = { viewModel.loadRoomDetail() },
                            onShare = { room ->
                                val shareText = viewModel.buildShareText(room)
                                if (onShareRoom != null) {
                                    onShareRoom(room, shareText)
                                } else {
                                    launchSystemShare(context, room.name, shareText)
                                }
                            },
                            onEdit = viewModel::openEditRoomForm,
                            onRequestDelete = viewModel::requestDeleteRoom,
                            onDismissDelete = viewModel::dismissDeleteDialog,
                            onConfirmDelete = viewModel::confirmDeleteRoom,
                            onRequestCancelBooking = viewModel::requestCancelBooking,
                            onDismissCancelBooking = viewModel::dismissCancelBookingDialog,
                            onConfirmCancelBooking = viewModel::confirmCancelBooking,
                            onToggleBookingForm = viewModel::toggleBookingForm,
                            onBookingTitleChanged = viewModel::onBookingTitleChanged,
                            onBookingBookedByChanged = viewModel::onBookingBookedByChanged,
                            onBookingDateChanged = viewModel::onBookingDateChanged,
                            onBookingStartTimeChanged = viewModel::onBookingStartTimeChanged,
                            onBookingEndTimeChanged = viewModel::onBookingEndTimeChanged,
                            onSelectTimeSlot = viewModel::onSelectTimeSlot,
                            onBookingAttendeesChanged = viewModel::onBookingAttendeesChanged,
                            onSubmitBooking = viewModel::submitBooking
                        )
                    }

                    is ScreenRoute.RoomForm -> {
                        RoomFormScreen(
                            state = formState,
                            onBack = viewModel::navigateBack,
                            onNameChanged = viewModel::onRoomNameChanged,
                            onBuildingChanged = viewModel::onRoomBuildingChanged,
                            onCapacityChanged = viewModel::onRoomCapacityChanged,
                            onEquipmentChanged = viewModel::onRoomEquipmentChanged,
                            onSubmit = viewModel::submitRoomForm
                        )
                    }
                }
            }
        }
    }
}

private fun launchSystemShare(context: Context, subject: String, text: String) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    val chooser = Intent.createChooser(sendIntent, "Поделиться аудиторией")
    context.startActivity(chooser)
}
