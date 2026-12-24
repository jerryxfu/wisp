package net.jerryxf.wisp.test

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.jerryxf.wisp.Wisp
import net.jerryxf.wisp.client.health.HealthMeter
import net.jerryxf.wisp.client.health.HealthMeter.State
import net.jerryxf.wisp.client.health.ServerHealth
import net.jerryxf.wisp.client.settings.MasterSwitch
import kotlin.math.abs

/** Ticks per second, ping, and telling a server that hangs from a connection that is gone. */
class HealthGameTest : FabricClientGameTest {
	override fun runTest(context: ClientGameTestContext) {
		if (!isSelected("health")) return
		madeUp()
		inTheGame(context)
		Wisp.logger.info("Wisp health gametest passed")
	}

	/** A server made up for it, because the ones in these tests cannot hang without the client hanging too. */
	private class Server(val tps: Double = 20.0, val answers: Boolean = true) {
		val meter = HealthMeter().apply { start(0.0) }
		var now = 0.0
		private var ticks = 0.0
		private var step = 0

		/** Lets time pass in steps of a client tick, and returns every state on the way. */
		fun run(seconds: Double, ticking: Boolean = true, connected: Boolean = true): List<State> = List((seconds * 20).toInt()) {
			now += 0.05
			step++
			if (ticking && connected) {
				val before = ticks
				ticks += tps / 20
				if ((before / 20).toInt() != (ticks / 20).toInt()) meter.clock(now, (ticks / 20).toLong() * 20)
			}
			if (answers && connected && step % 20 == 7) meter.pong(now, sent = now - 0.08)
			meter.state(now)
		}

		fun tps() = meter.tps(now, 20.0)
	}

	private fun madeUp() {
		for (tps in listOf(20.0, 12.0, 4.0)) {
			val server = Server(tps)
			// Nothing but the clock comes in here, once in 5 seconds at 4 ticks per second.
			server.run(15.0)
			check(server.run(20.0).all { it == State.FINE }) { "a server at $tps is slow, but it does not hang" }
			check(abs(server.tps()!! - tps) < 0.5) { "expected $tps, got ${server.tps()}" }
			check(server.meter.ping in 79..80) { "ping ${server.meter.ping}" }
		}

		val hanging = Server()
		hanging.run(10.0)
		val hang = hanging.run(6.0, ticking = false)
		check(State.HANGING in hang && State.LOST !in hang) { "expected a hang: ${hang.distinct()}" }
		check(hang.indexOf(State.HANGING) in 38..62) { "seen after ${hang.indexOf(State.HANGING)} ticks" }
		check(hanging.tps()!! < 15) { "ticks per second should sink meanwhile, got ${hanging.tps()}" }
		check(hanging.run(1.1).last() == State.FINE) { "it did not notice that the server is back" }

		val cut = Server()
		cut.run(10.0)
		val gone = cut.run(6.0, connected = false)
		check(State.LOST in gone && State.HANGING !in gone) { "expected no connection: ${gone.distinct()}" }

		val quiet = Server(answers = false)
		quiet.run(10.0)
		check(quiet.run(4.0, ticking = false).last() == State.SILENT) { "without pings there is no telling what is wrong" }

		// A server that always sends the same clock, or none.
		val fake = HealthMeter().apply { start(0.0) }
		for (second in 1..10) fake.clock(second.toDouble(), 6000)
		check(fake.tps(10.0, 20.0) == null) { "a clock that stands still says nothing" }
	}

	private fun inTheGame(context: ClientGameTestContext) {
		context.onClient {
			MasterSwitch.mode = MasterSwitch.Mode.AUTO
			ServerHealth.enabled = true
		}
		context.worldBuilder().create().use { world ->
			world.connection.waitForChunksRender()
			context.waitTicks(140)
			val (tps, ping) = context.fromClient { ServerHealth.tps to ServerHealth.ping }
			Wisp.logger.info("Health: {} TPS, {} ms", tps, ping)
			check(tps != null && tps in 15.0..20.0 && ping != null && ping < 200) { "$tps TPS, $ping ms" }
			context.liveScreenshot("wisp-health")

			world.server.runCommand("tick freeze")
			context.waitTicks(60)
			check(context.fromClient { ServerHealth.state } == State.FINE) { "a world that is frozen on purpose does not hang" }
			context.liveScreenshot("wisp-health-frozen")
			world.server.runCommand("tick unfreeze")
			context.waitTicks(10)
		}
	}
}
