package tn.tunisoum.app

import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage

/** Captures Robolectric : app/build/screens. */
object Screenshot { @OptIn(ExperimentalRoborazziApi::class) fun take(name: String) = captureScreenRoboImage("build/screens/$name.png") }
