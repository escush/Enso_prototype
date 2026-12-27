package com.timmnery.enso.core

/** 엔진에 떠 있는 탭 하나. [busy]면 지금 보고 있거나, 재생하거나, 쓰던 글이 있어서 내려놓으면 안 돼요. */
class Awake(val id: String, val seen: Long, val busy: Boolean = false)

/**
 * 메모리에서 내려놓을 탭. 최근에 본 것부터 [keep]개를 남기고(바쁜 탭도 셈에 넣어요), 남긴 것 중에서도 [old]보다 오래 안 본 것은 내려놔요.
 * 내려놓아도 목록에는 그대로 있고, 다시 누르면 보던 자리부터 열려요.
 */
fun naps(all: List<Awake>, keep: Int, old: Long, now: Long): List<String> {
    val room = (keep - all.count { it.busy }).coerceAtLeast(0)
    return all.filter { !it.busy }.sortedByDescending { it.seen }.filterIndexed { i, t -> i >= room || now - t.seen > old }.map { it.id }
}
