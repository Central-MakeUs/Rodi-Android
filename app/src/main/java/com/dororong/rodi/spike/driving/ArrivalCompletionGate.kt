package com.dororong.rodi.spike.driving

/**
 * 주행 완료 알림을 게시하는 도중 새 시작 명령이 들어오면 이전 완료는
 * 새 알림·서비스 종료에 영향을 주면 안 된다.
 * 호출은 서비스의 메인 스레드에서만 한다.
 */
internal class ArrivalCompletionGate {
    private var generation = 0L

    fun onSessionStarted() {
        generation++
    }

    fun capture(startId: Int): Ticket = Ticket(generation, startId)

    fun mayFinish(ticket: Ticket, hasActiveSession: Boolean): Boolean =
        ticket.generation == generation && !hasActiveSession

    internal data class Ticket(val generation: Long, val startId: Int)
}
