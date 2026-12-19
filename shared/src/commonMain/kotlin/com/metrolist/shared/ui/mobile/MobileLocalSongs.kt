@file:Suppress("FunctionName")

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.shared.ui.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.import_local_files
import com.metrolist.shared.generated.resources.import_local_folder
import com.metrolist.shared.generated.resources.local_songs_empty
import com.metrolist.shared.ui.icons.MetrolistIcons
import org.jetbrains.compose.resources.stringResource

/**
 * Import entry points for the local-songs collection. The platform owns the
 * document/folder picker; these buttons only invoke its callbacks, and are
 * hidden until the platform wires them.
 */
@Composable
internal fun LocalSongsImportControls(
    isEmpty: Boolean,
    onImportLocalAudioFiles: (() -> Unit)?,
    onImportLocalAudioFolder: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    if (onImportLocalAudioFiles == null && onImportLocalAudioFolder == null && !isEmpty) return
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (isEmpty) {
            Text(
                text = stringResource(Res.string.local_songs_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (onImportLocalAudioFiles != null || onImportLocalAudioFolder != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                onImportLocalAudioFiles?.let { onImport ->
                    Button(
                        onClick = onImport,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(MetrolistIcons.Outlined.LibraryMusic, contentDescription = null)
                        Text(
                            text = stringResource(Res.string.import_local_files),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
                onImportLocalAudioFolder?.let { onImport ->
                    OutlinedButton(
                        onClick = onImport,
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(Res.string.import_local_folder))
                    }
                }
            }
        }
    }
}
