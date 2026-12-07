/*
 * This file is part of Compass.
 * Copyright (C) 2026 Philipp Bobek <philipp.bobek@mailbox.org>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Compass is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.anshlabs.compass

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import org.osmdroid.config.Configuration
import java.io.File

@HiltAndroidApp class CompassApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        configureOsmdroid()
    }

    private fun configureOsmdroid() {
        val configuration = Configuration.getInstance()
        configuration.load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        // OpenStreetMap's tile usage policy requires an identifiable user agent
        // and storing the tile cache inside the app's private storage.
        configuration.userAgentValue = packageName
        val osmdroidBasePath = File(cacheDir, "osmdroid")
        configuration.osmdroidBasePath = osmdroidBasePath
        configuration.osmdroidTileCache = File(osmdroidBasePath, "tiles")
    }
}
