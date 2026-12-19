package com.coins.ui.screens

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.coins.bluetooth.BluetoothCoinTransfer
import com.coins.bluetooth.BluetoothState
import com.coins.bluetooth.TransferResult
import com.coins.data.PreferencesHelper
import com.coins.location.LocationHelper
import com.coins.model.Coin
import com.coins.ui.theme.CoinsPrimary
import com.coins.viewmodel.CoinsViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Screen for sending coins to other users via Bluetooth.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendScreen(
    navController: NavController,
    viewModel: CoinsViewModel,
) {
    val context = LocalContext.current
    var coins by remember { mutableStateOf(emptyList<Coin>()) }
    var balance by remember { mutableIntStateOf(0) }
    var availableCoins by rememberSaveable { mutableStateOf<List<Coin>>(emptyList()) }
    var selectedCoinIds by rememberSaveable { mutableStateOf(setOf<String>()) }
    var isScanning by rememberSaveable { mutableStateOf(false) }
    var isConnecting by rememberSaveable { mutableStateOf(false) }
    var discoveredDevices by rememberSaveable { mutableStateOf<List<BluetoothDevice>>(emptyList()) }
    var selectedDevice by rememberSaveable { mutableStateOf<BluetoothDevice?>(null) }
    var errorMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var successMessage by rememberSaveable { mutableStateOf<String?>(null) }
    
    val fullName = remember { PreferencesHelper.getFullName(context) }
    var gpsCoordinate by rememberSaveable { mutableStateOf("") }
    
    // Bluetooth transfer instance
    val bluetoothTransfer = remember { BluetoothCoinTransfer.create(context) }

    DisposableEffect(bluetoothTransfer) {
        onDispose { bluetoothTransfer.stop() }
    }
    
    // Collect flows
    LaunchedEffect(Unit) {
        viewModel.coins.collectLatest { coinsList ->
            coins = coinsList
        }
    }
    
    LaunchedEffect(Unit) {
        viewModel.balance.collectLatest { balanceValue ->
            balance = balanceValue
        }
    }

    LaunchedEffect(bluetoothTransfer) {
        bluetoothTransfer.state.collectLatest { state ->
            isScanning = state is BluetoothState.Scanning
            if (state is BluetoothState.Connecting) isConnecting = true
        }
    }
    
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    
    fun startBluetoothScan() {
        isScanning = true
        discoveredDevices = emptyList()
        
        // Use the new Bluetooth API
        if (bluetoothTransfer.hasDiscoveryPermissions()) {
            if (bluetoothTransfer.isBluetoothEnabled()) {
                // Start BLE scanning
                bluetoothTransfer.startDiscovery(
                    onDeviceDiscovered = { device ->
                        // Add device to discovered list if not already present
                        if (!discoveredDevices.any { it.address == device.address }) {
                            discoveredDevices = discoveredDevices + device
                        }
                    },
                    onError = { error ->
                        errorMessage = error
                        isScanning = false
                    }
                )
            } else {
                errorMessage = "Bluetooth is not enabled"
                isScanning = false
            }
        } else {
            errorMessage = "Bluetooth permissions required"
            isScanning = false
        }
    }
    
    // Bluetooth permissions
    val bluetoothPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.all { it.value } && bluetoothTransfer.hasDiscoveryPermissions()) {
            startBluetoothScan()
        } else {
            errorMessage = "Bluetooth and location permissions are required to scan for devices"
            isScanning = false
        }
    }
    
    // Location permissions (required for Bluetooth scanning on Android 12+)
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.values.any { it }) {
            LocationHelper.getCurrentLocation(context) { loc ->
                gpsCoordinate = loc
            }
        }
    }
    
    fun checkAndRequestPermissions() {
        if (!bluetoothTransfer.isBluetoothAvailable()) {
            errorMessage = "Bluetooth not supported on this device"
            return
        }

        if (!bluetoothTransfer.isBluetoothEnabled()) {
            val enableBtIntent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            ) {
                context.startActivity(enableBtIntent)
            } else {
                errorMessage = "Bluetooth permission required to enable Bluetooth"
            }
            return
        }

        val missingPermissions = bluetoothTransfer.getDiscoveryPermissionsToRequest()
        if (missingPermissions.isEmpty() && bluetoothTransfer.hasDiscoveryPermissions()) {
            startBluetoothScan()
        } else if (missingPermissions.isEmpty()) {
            errorMessage = "Bluetooth permissions are required to scan for devices"
        } else {
            bluetoothPermissionLauncher.launch(missingPermissions.toTypedArray())
        }
    }
    
    fun fetchDeviceLocation() {
        if (LocationHelper.hasLocationPermission(context)) {
            LocationHelper.getCurrentLocation(context) { loc ->
                gpsCoordinate = loc
            }
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                )
            )
        }
    }
    
    // Filter coins that can be sent (not destroyed, owned by current user)
    LaunchedEffect(coins) {
        availableCoins = coins.filter {
            !it.isDestroyed && it.ownerId == viewModel.holderId && it.tokenBundle.isNotBlank()
        }
    }
    
    // Fetch location on startup
    LaunchedEffect(Unit) {
        fetchDeviceLocation()
    }
    
    // Show error messages
    LaunchedEffect(errorMessage) {
        errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            errorMessage = null
        }
    }
    
    // Show success messages
    LaunchedEffect(successMessage) {
        successMessage?.let {
            snackbarHostState.showSnackbar(it)
            successMessage = null
        }
    }
    
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Send Coins") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = CoinsPrimary,
                ),
            )
        },
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState)
        },
        content = { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Current balance
                Card(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "Current Balance",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = "€$balance",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                    }
                }
                
                // Available coins to send
                Card(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    ) {
                        Text(
                            text = "Select Coins to Send",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        if (availableCoins.isEmpty()) {
                            Text(
                                text = "No coins available to send",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = 16.dp),
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 200.dp),
                            ) {
                                items(availableCoins) { coin ->
                                    val isSelected = selectedCoinIds.contains(coin.coinId)
                                    Card(
                                        onClick = {
                                            selectedCoinIds = if (isSelected) {
                                                selectedCoinIds - coin.coinId
                                            } else {
                                                selectedCoinIds + coin.coinId
                                            }
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        colors = CardDefaults.cardColors(
                                            containerColor = if (isSelected) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surface
                                            }
                                        ),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Checkbox(
                                                checked = isSelected,
                                                onCheckedChange = {
                                                    selectedCoinIds = if (isSelected) {
                                                        selectedCoinIds - coin.coinId
                                                    } else {
                                                        selectedCoinIds + coin.coinId
                                                    }
                                                },
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column {
                                                Text(
                                                    text = "Coin ID: ${coin.coinId.take(30)}${if (coin.coinId.length > 30) "..." else ""}",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                )
                                                Text(
                                                    text = "Value: €${coin.amountCents / 100}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                )
                                                Text(
                                                    text = "Location: ${coin.gpsCoordinate}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                
                // Bluetooth device selection
                Card(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    ) {
                        Text(
                            text = "Select Recipient Device",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        if (discoveredDevices.isEmpty() && !isScanning) {
                            Text(
                                text = "No devices discovered yet",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = 16.dp),
                            )
                        } else if (isScanning) {
                            CircularProgressIndicator(
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                            )
                            Text(
                                text = "Scanning for devices...",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 150.dp),
                            ) {
                                items(discoveredDevices) { device ->
                                    val isSelected = selectedDevice == device
                                    Card(
                                        onClick = { selectedDevice = device },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        colors = CardDefaults.cardColors(
                                            containerColor = if (isSelected) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surface
                                            }
                                        ),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            RadioButton(
                                                selected = isSelected,
                                                onClick = { selectedDevice = device },
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column {
                                                Text(
                                                    text = device.name ?: "Unknown Device",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                )
                                                Text(
                                                    text = device.address,
                                                    style = MaterialTheme.typography.bodySmall,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { checkAndRequestPermissions() },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Scan",
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Scan for Devices")
                        }
                        Text(
                            text = "On the other phone, open Receive Coins and tap Start Receiving. Accept any Bluetooth pairing request.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                
                // Current location
                Card(
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    ) {
                        Text(
                            text = "Your Location",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = gpsCoordinate.ifEmpty { "Fetching location..." },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { fetchDeviceLocation() },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Refresh Location")
                        }
                    }
                }
                
                Spacer(modifier = Modifier.weight(1f))
                
                // Send button
                Button(
                    onClick = {
                        if (selectedCoinIds.isEmpty()) {
                            errorMessage = "Please select at least one coin to send"
                            return@Button
                        }
                        if (selectedDevice == null) {
                            errorMessage = "Please select a recipient device"
                            return@Button
                        }
                        if (gpsCoordinate.isEmpty()) {
                            errorMessage = "Please wait for location to be fetched"
                            return@Button
                        }
                        
                        // Connect to the selected device and send coins
                        isConnecting = true
                        bluetoothTransfer.connectToDevice(
                            device = selectedDevice!!,
                            onConnected = {
                                scope.launch {
                                    val remote = bluetoothTransfer.remoteHolder
                                    if (remote == null) {
                                        errorMessage = "The receiver identity could not be verified"
                                        isConnecting = false
                                        bluetoothTransfer.disconnect()
                                        return@launch
                                    }
                                    val ids = selectedCoinIds.toList()
                                    var failed = false
                                    ids.forEach { coinId ->
                                        val coin = coins.find { it.coinId == coinId }
                                        if (coin == null) {
                                            failed = true
                                            errorMessage = "Coin not found"
                                            return@forEach
                                        }
                                        val prepared = viewModel.prepareTransfer(
                                            coinId = coin.coinId,
                                            receiverId = remote.id,
                                            receiverPublicKey = remote.publicKey,
                                            senderGps = gpsCoordinate,
                                        )
                                        if (prepared == null) {
                                            failed = true
                                            errorMessage = viewModel.error.value
                                                ?: "Failed to prepare transfer"
                                            return@forEach
                                        }
                                        val result = CompletableDeferred<String?>()
                                        bluetoothTransfer.sendCoin(
                                            coin = prepared,
                                            onSuccess = { result.complete(null) },
                                            onError = { error -> result.complete(error) },
                                        )
                                        val sendError = result.await()
                                        if (sendError != null) {
                                            failed = true
                                            errorMessage = "Failed to send coin: $sendError"
                                        } else {
                                            val saved = viewModel.completeTransfer(prepared)
                                            if (!saved) {
                                                failed = true
                                                errorMessage = viewModel.error.value
                                                    ?: "Failed to save sent coin"
                                            }
                                        }
                                    }
                                    selectedCoinIds = emptySet()
                                    selectedDevice = null
                                    isConnecting = false
                                    bluetoothTransfer.disconnect()
                                    if (!failed) successMessage = "Transfer complete"
                                }
                            },
                            onError = { error ->
                                scope.launch {
                                    isConnecting = false
                                    errorMessage = "Failed to connect: $error"
                                }
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = selectedCoinIds.isNotEmpty() && selectedDevice != null && gpsCoordinate.isNotEmpty() && !isConnecting,
                ) {
                    Text(if (isConnecting) "Connecting..." else "Send Selected Coins")
                }
            }
        },
    )
}