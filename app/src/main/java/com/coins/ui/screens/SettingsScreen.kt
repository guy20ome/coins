package com.coins.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.coins.data.PreferencesHelper
import com.coins.ui.theme.CoinsPrimary
import com.coins.viewmodel.CoinsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    navController: NavController,
    viewModel: CoinsViewModel,
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val holderId = remember { viewModel.holderId }
    val holderPublicKey = remember { viewModel.holderPublicKey }
    val fullName = remember { PreferencesHelper.getFullName(context) }
    val email = remember { PreferencesHelper.getEmail(context) }
    var redemptionEndpoint by remember {
        mutableStateOf(PreferencesHelper.getRedemptionEndpoint(context))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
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
        content = { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                Text(
                    text = "User Profile",
                    style = MaterialTheme.typography.titleLarge,
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = "Full Name",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column {
                                Text(
                                    text = "Full Name",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = fullName.ifEmpty { "Not provided" },
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }

                        HorizontalDivider()

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Email,
                                contentDescription = "Email",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column {
                                Text(
                                    text = "Email",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = email.ifEmpty { "Not provided" },
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }
                    }
                }

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Donor holder ID", style = MaterialTheme.typography.labelMedium)
                        Text(holderId, style = MaterialTheme.typography.bodySmall)
                        Text("Donor public key", style = MaterialTheme.typography.labelMedium)
                        Text(holderPublicKey, style = MaterialTheme.typography.bodySmall)
                        Button(
                            onClick = { clipboardManager.setText(AnnotatedString(holderPublicKey)) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Copy Donor Public Key")
                        }
                    }
                }

                OutlinedTextField(
                    value = redemptionEndpoint,
                    onValueChange = { redemptionEndpoint = it },
                    label = { Text("Redemption URL") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        PreferencesHelper.setRedemptionEndpoint(
                            context,
                            redemptionEndpoint.trim(),
                        )
                    },
                    enabled = redemptionEndpoint.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Save Redemption URL")
                }
            }
        },
    )
}
