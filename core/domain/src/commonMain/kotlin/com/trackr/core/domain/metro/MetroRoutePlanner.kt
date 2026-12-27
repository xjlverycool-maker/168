package com.trackr.core.domain.metro

import com.trackr.core.model.MetroNetwork
import com.trackr.core.model.MetroRouteLeg
import com.trackr.core.model.MetroRoutePlan

/**
 * 纯地铁站到站规划：相邻站边权 1，站内换乘边权 4（少换乘优先于多坐一两站）。
 * 不依赖高德 Key 或实时公交数据，离线也能给换乘步骤。
 */
object MetroRoutePlanner {
    private data class Node(val line: String, val station: String)
    private data class Edge(val to: Int, val weight: Int)
    private const val TRANSFER_WEIGHT = 4

    fun plan(network: MetroNetwork, origin: String, destination: String): MetroRoutePlan? {
        if (origin == destination) {
            return MetroRoutePlan(origin, destination, emptyList(), transferCount = 0, stopCount = 0)
        }
        val nodes = buildList {
            network.lines.forEach { line ->
                line.stops.forEach { stop -> add(Node(line.name, stop.name)) }
            }
        }
        if (nodes.isEmpty()) return null
        val index = nodes.withIndex().associate { it.value to it.index }
        val edges = Array(nodes.size) { mutableListOf<Edge>() }

        network.lines.forEach { line ->
            val ids = line.stops.mapNotNull { stop -> index[Node(line.name, stop.name)] }
            for (i in 0 until ids.lastIndex) {
                edges[ids[i]].add(Edge(ids[i + 1], 1))
                edges[ids[i + 1]].add(Edge(ids[i], 1))
            }
            if (line.loop && ids.size > 2) {
                edges[ids.last()].add(Edge(ids.first(), 1))
                edges[ids.first()].add(Edge(ids.last(), 1))
            }
        }

        nodes.indices.groupBy { nodes[it].station }.values.forEach { group ->
            if (group.size > 1) {
                group.forEach { from ->
                    group.forEach { to ->
                        if (from != to) edges[from].add(Edge(to, TRANSFER_WEIGHT))
                    }
                }
            }
        }

        val dist = IntArray(nodes.size) { Int.MAX_VALUE }
        val previous = IntArray(nodes.size) { -1 }
        val visited = BooleanArray(nodes.size)
        nodes.indices.filter { nodes[it].station == origin }.forEach { dist[it] = 0 }
        repeat(nodes.size) {
            var current = -1
            var best = Int.MAX_VALUE
            for (i in nodes.indices) {
                if (!visited[i] && dist[i] < best) {
                    best = dist[i]
                    current = i
                }
            }
            if (current == -1) return@repeat
            visited[current] = true
            edges[current].forEach { edge ->
                if (!visited[edge.to] && dist[current] != Int.MAX_VALUE) {
                    val candidate = dist[current] + edge.weight
                    if (candidate < dist[edge.to]) {
                        dist[edge.to] = candidate
                        previous[edge.to] = current
                    }
                }
            }
        }

        var target = -1
        var targetDistance = Int.MAX_VALUE
        for (i in nodes.indices) {
            if (nodes[i].station == destination && dist[i] < targetDistance) {
                target = i
                targetDistance = dist[i]
            }
        }
        if (target == -1) return null

        val path = mutableListOf<Node>()
        var cursor = target
        while (cursor != -1) {
            path += nodes[cursor]
            cursor = previous[cursor]
        }
        path.reverse()
        if (path.isEmpty() || path.first().station != origin) return null

        val colors = network.lines.associate { it.name to it.colorHex }
        val legs = mutableListOf<MetroRouteLeg>()
        var currentLine = path.first().line
        var legStart = path.first().station
        var stopCount = 0
        for (i in 1 until path.size) {
            val previousNode = path[i - 1]
            val node = path[i]
            if (node.line == previousNode.line) {
                stopCount += 1
            } else {
                if (stopCount > 0) {
                    legs += MetroRouteLeg(
                        lineName = currentLine,
                        colorHex = colors[currentLine].orEmpty(),
                        fromStation = legStart,
                        toStation = previousNode.station,
                        stopCount = stopCount,
                    )
                }
                currentLine = node.line
                legStart = node.station
                stopCount = 0
            }
        }
        if (stopCount > 0) {
            legs += MetroRouteLeg(
                lineName = currentLine,
                colorHex = colors[currentLine].orEmpty(),
                fromStation = legStart,
                toStation = path.last().station,
                stopCount = stopCount,
            )
        }
        return MetroRoutePlan(
            origin = origin,
            destination = destination,
            legs = legs,
            transferCount = (legs.size - 1).coerceAtLeast(0),
            stopCount = legs.sumOf { it.stopCount },
        )
    }
}
