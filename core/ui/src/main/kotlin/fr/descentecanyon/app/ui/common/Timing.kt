package fr.descentecanyon.app.ui.common

/** A clock that only goes forward, in milliseconds: to time a computation (the wall clock can jump). */
fun monotonicNowMs(): Long = System.nanoTime() / 1_000_000
