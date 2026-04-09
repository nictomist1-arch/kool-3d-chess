package chess3d

import de.fabmax.kool.KoolApplication
import de.fabmax.kool.addScene
import de.fabmax.kool.input.Input
import de.fabmax.kool.math.Vec3f
import de.fabmax.kool.math.deg
import de.fabmax.kool.math.RayD
import de.fabmax.kool.math.RayTest
import de.fabmax.kool.modules.ksl.KslPbrShader
import de.fabmax.kool.modules.ui2.*
import de.fabmax.kool.pipeline.ClearColorLoad
import de.fabmax.kool.scene.*
import de.fabmax.kool.util.Color

enum class Side {
    WHITE, BLACK;
    fun opposite(): Side = if (this == WHITE) BLACK else WHITE
}

enum class PieceType {
    KING, QUEEN, ROOK, BISHOP, KNIGHT, PAWN
}

data class Pos(val file: Int, val rank: Int) {
    fun isInside(): Boolean = file in 0..7 && rank in 0..7
}

data class Piece(val id: Int, val side: Side, val type: PieceType, val moved: Boolean = false)

data class Move(
    val from: Pos,
    val to: Pos,
    val promotion: PieceType? = null,
    val isKingCastle: Boolean = false,
    val isQueenCastle: Boolean = false,
    val isEnPassant: Boolean = false
)

class ChessGame {
    private val board: Array<Piece?> = Array(64) { null }
    var sideToMove: Side = Side.WHITE
        private set
    var enPassantTarget: Pos? = null
        private set
    var halfMoveClock: Int = 0
        private set
    var fullMoveNumber: Int = 1
        private set
    var gameOverText: String? = null
        private set

    init {
        setupInitialPosition()
    }

    fun getPiece(pos: Pos): Piece? = if (pos.isInside()) board[indexOf(pos)] else null

    fun allPieces(): List<Pair<Pos, Piece>> {
        val list = mutableListOf<Pair<Pos, Piece>>()
        for (r in 0..7) {
            for (f in 0..7) {
                val p = getPiece(Pos(f, r))
                if (p != null) list += Pos(f, r) to p
            }
        }
        return list
    }

    fun legalMovesFrom(from: Pos): List<Move> {
        val piece = getPiece(from) ?: return emptyList()
        if (piece.side != sideToMove || gameOverText != null) return emptyList()
        return pseudoMovesFrom(from, piece).filter { isMoveLegal(it, piece.side) }
    }

    fun tryMakeMove(move: Move): Boolean {
        if (gameOverText != null) return false
        val piece = getPiece(move.from) ?: return false
        if (piece.side != sideToMove) return false
        if (!legalMovesFrom(move.from).contains(move)) return false
        applyMove(move)
        updateGameEnd()
        return true
    }

    private fun setupInitialPosition() {
        var idCounter = 1
        fun put(pos: Pos, side: Side, type: PieceType) {
            board[indexOf(pos)] = Piece(idCounter++, side, type, moved = false)
        }

        for (f in 0..7) {
            put(Pos(f, 1), Side.WHITE, PieceType.PAWN)
            put(Pos(f, 6), Side.BLACK, PieceType.PAWN)
        }
        val back = listOf(
            PieceType.ROOK, PieceType.KNIGHT, PieceType.BISHOP, PieceType.QUEEN,
            PieceType.KING, PieceType.BISHOP, PieceType.KNIGHT, PieceType.ROOK
        )
        for (f in 0..7) {
            put(Pos(f, 0), Side.WHITE, back[f])
            put(Pos(f, 7), Side.BLACK, back[f])
        }
    }

    private fun indexOf(pos: Pos): Int = pos.rank * 8 + pos.file

    private fun setPiece(pos: Pos, piece: Piece?) {
        board[indexOf(pos)] = piece
    }

    private fun pseudoMovesFrom(from: Pos, piece: Piece): List<Move> {
        return when (piece.type) {
            PieceType.PAWN -> pawnMoves(from, piece)
            PieceType.KNIGHT -> knightMoves(from, piece)
            PieceType.BISHOP -> slidingMoves(from, piece, listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1))
            PieceType.ROOK -> slidingMoves(from, piece, listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1))
            PieceType.QUEEN -> slidingMoves(from, piece, listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1, 1 to 0, -1 to 0, 0 to 1, 0 to -1))
            PieceType.KING -> kingMoves(from, piece)
        }
    }

    private fun pawnMoves(from: Pos, piece: Piece): List<Move> {
        val dir = if (piece.side == Side.WHITE) 1 else -1
        val startRank = if (piece.side == Side.WHITE) 1 else 6
        val promotionRank = if (piece.side == Side.WHITE) 7 else 0
        val out = mutableListOf<Move>()

        val oneStep = Pos(from.file, from.rank + dir)
        if (oneStep.isInside() && getPiece(oneStep) == null) {
            if (oneStep.rank == promotionRank) {
                for (promo in listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT)) {
                    out += Move(from, oneStep, promotion = promo)
                }
            } else {
                out += Move(from, oneStep)
            }
            val twoStep = Pos(from.file, from.rank + 2 * dir)
            if (from.rank == startRank && getPiece(twoStep) == null) {
                out += Move(from, twoStep)
            }
        }

        for (df in listOf(-1, 1)) {
            val cap = Pos(from.file + df, from.rank + dir)
            if (!cap.isInside()) continue
            val target = getPiece(cap)
            if (target != null && target.side != piece.side) {
                if (cap.rank == promotionRank) {
                    for (promo in listOf(PieceType.QUEEN, PieceType.ROOK, PieceType.BISHOP, PieceType.KNIGHT)) {
                        out += Move(from, cap, promotion = promo)
                    }
                } else {
                    out += Move(from, cap)
                }
            }
            if (enPassantTarget == cap) {
                out += Move(from, cap, isEnPassant = true)
            }
        }
        return out
    }

    private fun knightMoves(from: Pos, piece: Piece): List<Move> {
        val out = mutableListOf<Move>()
        val jumps = listOf(1 to 2, 2 to 1, -1 to 2, -2 to 1, 1 to -2, 2 to -1, -1 to -2, -2 to -1)
        for ((dx, dy) in jumps) {
            val to = Pos(from.file + dx, from.rank + dy)
            if (!to.isInside()) continue
            val t = getPiece(to)
            if (t == null || t.side != piece.side) out += Move(from, to)
        }
        return out
    }

    private fun slidingMoves(from: Pos, piece: Piece, dirs: List<Pair<Int, Int>>): List<Move> {
        val out = mutableListOf<Move>()
        for ((dx, dy) in dirs) {
            var x = from.file + dx
            var y = from.rank + dy
            while (Pos(x, y).isInside()) {
                val to = Pos(x, y)
                val t = getPiece(to)
                if (t == null) {
                    out += Move(from, to)
                } else {
                    if (t.side != piece.side) out += Move(from, to)
                    break
                }
                x += dx
                y += dy
            }
        }
        return out
    }

    private fun kingMoves(from: Pos, piece: Piece): List<Move> {
        val out = mutableListOf<Move>()
        for (dx in -1..1) for (dy in -1..1) {
            if (dx == 0 && dy == 0) continue
            val to = Pos(from.file + dx, from.rank + dy)
            if (!to.isInside()) continue
            val t = getPiece(to)
            if (t == null || t.side != piece.side) out += Move(from, to)
        }
        if (!piece.moved && !isKingInCheck(piece.side)) {
            val rank = if (piece.side == Side.WHITE) 0 else 7
            val rookKing = getPiece(Pos(7, rank))
            if (rookKing?.type == PieceType.ROOK && !rookKing.moved &&
                getPiece(Pos(5, rank)) == null && getPiece(Pos(6, rank)) == null &&
                !isSquareAttacked(Pos(5, rank), piece.side.opposite()) &&
                !isSquareAttacked(Pos(6, rank), piece.side.opposite())
            ) {
                out += Move(from, Pos(6, rank), isKingCastle = true)
            }
            val rookQueen = getPiece(Pos(0, rank))
            if (rookQueen?.type == PieceType.ROOK && !rookQueen.moved &&
                getPiece(Pos(1, rank)) == null && getPiece(Pos(2, rank)) == null && getPiece(Pos(3, rank)) == null &&
                !isSquareAttacked(Pos(3, rank), piece.side.opposite()) &&
                !isSquareAttacked(Pos(2, rank), piece.side.opposite())
            ) {
                out += Move(from, Pos(2, rank), isQueenCastle = true)
            }
        }
        return out
    }

    private fun isMoveLegal(move: Move, side: Side): Boolean {
        val backup = board.copyOf()
        val backupEnPassant = enPassantTarget
        val backupHalf = halfMoveClock
        val backupFull = fullMoveNumber
        val backupTurn = sideToMove
        applyMove(move, dryRun = true)
        val legal = !isKingInCheck(side)
        for (i in board.indices) board[i] = backup[i]
        enPassantTarget = backupEnPassant
        halfMoveClock = backupHalf
        fullMoveNumber = backupFull
        sideToMove = backupTurn
        return legal
    }

    private fun applyMove(move: Move, dryRun: Boolean = false) {
        val movingPiece = getPiece(move.from) ?: return
        val capturedBefore = getPiece(move.to)
        setPiece(move.from, null)

        if (move.isEnPassant) {
            val capRank = if (movingPiece.side == Side.WHITE) move.to.rank - 1 else move.to.rank + 1
            setPiece(Pos(move.to.file, capRank), null)
        }

        var newPiece = movingPiece.copy(moved = true)
        if (movingPiece.type == PieceType.PAWN && move.promotion != null) {
            newPiece = newPiece.copy(type = move.promotion)
        }
        setPiece(move.to, newPiece)

        if (move.isKingCastle) {
            val rank = if (movingPiece.side == Side.WHITE) 0 else 7
            val rook = getPiece(Pos(7, rank))
            setPiece(Pos(7, rank), null)
            if (rook != null) setPiece(Pos(5, rank), rook.copy(moved = true))
        }
        if (move.isQueenCastle) {
            val rank = if (movingPiece.side == Side.WHITE) 0 else 7
            val rook = getPiece(Pos(0, rank))
            setPiece(Pos(0, rank), null)
            if (rook != null) setPiece(Pos(3, rank), rook.copy(moved = true))
        }

        enPassantTarget = null
        if (movingPiece.type == PieceType.PAWN && kotlin.math.abs(move.to.rank - move.from.rank) == 2) {
            val passRank = (move.to.rank + move.from.rank) / 2
            enPassantTarget = Pos(move.from.file, passRank)
        }

        val wasCapture = capturedBefore != null || move.isEnPassant
        halfMoveClock = if (movingPiece.type == PieceType.PAWN || wasCapture) 0 else halfMoveClock + 1
        if (sideToMove == Side.BLACK) fullMoveNumber += 1
        sideToMove = sideToMove.opposite()
        if (!dryRun) gameOverText = null
    }

    private fun isKingInCheck(side: Side): Boolean {
        val kingPos = allPieces().firstOrNull { it.second.side == side && it.second.type == PieceType.KING }?.first ?: return false
        return isSquareAttacked(kingPos, side.opposite())
    }

    private fun isSquareAttacked(pos: Pos, bySide: Side): Boolean {
        for ((from, p) in allPieces()) {
            if (p.side != bySide) continue
            when (p.type) {
                PieceType.PAWN -> {
                    val dir = if (p.side == Side.WHITE) 1 else -1
                    if (Pos(from.file - 1, from.rank + dir) == pos || Pos(from.file + 1, from.rank + dir) == pos) return true
                }
                PieceType.KNIGHT -> {
                    val jumps = listOf(1 to 2, 2 to 1, -1 to 2, -2 to 1, 1 to -2, 2 to -1, -1 to -2, -2 to -1)
                    if (jumps.any { (dx, dy) -> Pos(from.file + dx, from.rank + dy) == pos }) return true
                }
                PieceType.BISHOP -> if (attacksAlong(from, pos, listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1))) return true
                PieceType.ROOK -> if (attacksAlong(from, pos, listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1))) return true
                PieceType.QUEEN -> if (attacksAlong(from, pos, listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1, 1 to 0, -1 to 0, 0 to 1, 0 to -1))) return true
                PieceType.KING -> {
                    if (kotlin.math.abs(from.file - pos.file) <= 1 && kotlin.math.abs(from.rank - pos.rank) <= 1) return true
                }
            }
        }
        return false
    }

    private fun attacksAlong(from: Pos, target: Pos, dirs: List<Pair<Int, Int>>): Boolean {
        for ((dx, dy) in dirs) {
            var x = from.file + dx
            var y = from.rank + dy
            while (Pos(x, y).isInside()) {
                val cur = Pos(x, y)
                if (cur == target) return true
                if (getPiece(cur) != null) break
                x += dx
                y += dy
            }
        }
        return false
    }

    private fun allLegalMoves(side: Side): List<Move> {
        if (side != sideToMove) return emptyList()
        return allPieces()
            .filter { it.second.side == side }
            .flatMap { (from, _) -> legalMovesFrom(from) }
    }

    private fun isInsufficientMaterial(): Boolean {
        val pieces = allPieces().map { it.second }
        val nonKings = pieces.filter { it.type != PieceType.KING }
        if (nonKings.isEmpty()) return true
        if (nonKings.size == 1 && (nonKings[0].type == PieceType.BISHOP || nonKings[0].type == PieceType.KNIGHT)) return true
        return false
    }

    private fun updateGameEnd() {
        if (halfMoveClock >= 100) {
            gameOverText = "Ничья по правилу 50 ходов"
            return
        }
        if (isInsufficientMaterial()) {
            gameOverText = "Ничья: недостаточно материала"
            return
        }
        val legal = allLegalMoves(sideToMove)
        if (legal.isEmpty()) {
            gameOverText = if (isKingInCheck(sideToMove)) {
                "Мат! Победа ${sideToMove.opposite().name}"
            } else {
                "Пат. Ничья"
            }
        }
    }
}

private data class PieceVisual(
    val node: Node,
    var x: Float,
    var y: Float,
    var z: Float,
    var visible: Boolean
)

private data class UiState(
    var selected: Pos? = null,
    var selectedPromotion: PieceType = PieceType.QUEEN
)

private fun posToText(pos: Pos): String {
    val fileChar = ('a'.code + pos.file).toChar()
    val rankChar = ('1'.code + pos.rank).toChar()
    return "$fileChar$rankChar"
}

private fun pieceText(p: Piece): String {
    val side = if (p.side == Side.WHITE) "W" else "B"
    val t = when (p.type) {
        PieceType.KING -> "K"
        PieceType.QUEEN -> "Q"
        PieceType.ROOK -> "R"
        PieceType.BISHOP -> "B"
        PieceType.KNIGHT -> "N"
        PieceType.PAWN -> "P"
    }
    return side + t
}

fun main() = KoolApplication {
    val game = ChessGame()
    val uiState = UiState()
    val visuals = mutableMapOf<Int, PieceVisual>()
    val boardSquaresByNode = mutableMapOf<Node, Pos>()

    fun handleBoardClick(pos: Pos) {
        val piece = game.getPiece(pos)
        val selected = uiState.selected
        if (selected == null) {
            if (piece != null && piece.side == game.sideToMove) {
                uiState.selected = pos
            }
            return
        }

        if (selected == pos) {
            uiState.selected = null
            return
        }

        val legal = game.legalMovesFrom(selected)
        val chosen = legal.firstOrNull {
            it.to == pos && (it.promotion == null || it.promotion == uiState.selectedPromotion)
        } ?: legal.firstOrNull { it.to == pos && it.promotion == null }

        if (chosen != null) {
            game.tryMakeMove(chosen)
            uiState.selected = null
        } else if (piece != null && piece.side == game.sideToMove) {
            uiState.selected = pos
        } else {
            uiState.selected = null
        }
    }

    addScene {
        defaultOrbitCamera()
        lighting.singleDirectionalLight {
            setup(Vec3f(-1f, -2f, -1f))
            setColor(Color.WHITE, 6f)
        }

        for (r in 0..7) {
            for (f in 0..7) {
                val sq = addColorMesh {
                    generate { cube { colored() } }
                    shader = KslPbrShader {
                        color { vertexColor() }
                        metallic(0f)
                        roughness(0.35f)
                    }
                }
                sq.transform.translate(f - 3.5f, -0.5f, r - 3.5f)
                sq.transform.scale(Vec3f(0.98f, 0.15f, 0.98f))
                boardSquaresByNode[sq] = Pos(f, r)
            }
        }

        fun typeHeight(type: PieceType): Float {
            return when (type) {
                PieceType.PAWN -> 0.45f
                PieceType.KNIGHT -> 0.60f
                PieceType.BISHOP -> 0.70f
                PieceType.ROOK -> 0.75f
                PieceType.QUEEN -> 0.90f
                PieceType.KING -> 1.00f
            }
        }

        game.allPieces().forEach { (_, piece) ->
            val node = addColorMesh {
                generate { cube { colored() } }
                shader = KslPbrShader {
                    color { vertexColor() }
                    metallic(0f)
                    roughness(0.2f)
                }
            }
            node.isPickable = false
            node.transform.scale(Vec3f(0.6f, typeHeight(piece.type), 0.6f))
            visuals[piece.id] = PieceVisual(node, 0f, 0f, 0f, visible = false)
        }

        val pickRay = RayD()
        val rayTest = RayTest()

        onUpdate {
            val pointer = Input.pointer.primaryPointer
            if (pointer.isLeftButtonClicked) {
                if (computePickRay(pointer, pickRay)) {
                    rayTest.clear(camera = camera)
                    rayTest.ray.set(pickRay)
                    rayTest.collectHitGeometry(this)
                    if (rayTest.isHit) {
                        val clickedPos = boardSquaresByNode[rayTest.hitNode]
                        if (clickedPos != null) {
                            handleBoardClick(clickedPos)
                            pointer.consume()
                        }
                    }
                }
            }

            val present = game.allPieces().associate { it.second.id to it }

            for ((id, vis) in visuals) {
                val pair = present[id]
                if (pair == null) {
                    if (vis.visible) {
                        val nx = vis.x
                        val ny = -20f
                        val nz = vis.z
                        vis.node.transform.translate(0f, ny - vis.y, 0f)
                        vis.x = nx
                        vis.y = ny
                        vis.z = nz
                        vis.visible = false
                    }
                } else {
                    val (pos, piece) = pair
                    val nx = pos.file - 3.5f
                    val nz = pos.rank - 3.5f
                    val ny = 0.25f
                    val dx = nx - vis.x
                    val dy = ny - vis.y
                    val dz = nz - vis.z
                    vis.node.transform.translate(dx, dy, dz)
                    vis.x = nx
                    vis.y = ny
                    vis.z = nz
                    vis.visible = true

                    if (piece.type == PieceType.KING) {
                        vis.node.transform.rotate((-0.2f).deg, Vec3f.Y_AXIS)
                    }
                }
            }
        }
    }

    addScene {
        setupUiScene(ClearColorLoad)

        fun legalTargetsFromSelected(): Set<Pos> {
            val from = uiState.selected ?: return emptySet()
            return game.legalMovesFrom(from).map { it.to }.toSet()
        }

        addPanelSurface {
            modifier
                .align(AlignmentX.Start, AlignmentY.Top)
                .margin(16.dp)
                .padding(12.dp)
                .background(RoundRectBackground(Color(0f, 0f, 0f, 0.65f), 12.dp))

            Column {
                Text("3D Chess / kool-engine") { }
                Text("Ход: ${game.sideToMove}") { }
                Text("Выбрано: ${uiState.selected?.let { posToText(it) } ?: "-"}") { }
                Text("Промоция: ${uiState.selectedPromotion}") { }
                Text(game.gameOverText ?: "Игра продолжается") { }

                Row {
                    Button("Q") { modifier.margin(end = 6.dp).onClick { uiState.selectedPromotion = PieceType.QUEEN } }
                    Button("R") { modifier.margin(end = 6.dp).onClick { uiState.selectedPromotion = PieceType.ROOK } }
                    Button("B") { modifier.margin(end = 6.dp).onClick { uiState.selectedPromotion = PieceType.BISHOP } }
                    Button("N") { modifier.onClick { uiState.selectedPromotion = PieceType.KNIGHT } }
                }
            }
        }

        addPanelSurface {
            modifier
                .align(AlignmentX.Center, AlignmentY.Center)
                .padding(10.dp)
                .background(RoundRectBackground(Color(0f, 0f, 0f, 0.45f), 10.dp))

            Column {
                val legalTargets = legalTargetsFromSelected()
                for (rank in 7 downTo 0) {
                    Row {
                        for (file in 0..7) {
                            val pos = Pos(file, rank)
                            val piece = game.getPiece(pos)
                            val isSelected = uiState.selected == pos
                            val bgColor = when {
                                isSelected -> Color(0.2f, 0.8f, 0.3f, 0.9f)
                                pos in legalTargets -> Color(0.2f, 0.6f, 1f, 0.85f)
                                (file + rank) % 2 == 0 -> Color(0.92f, 0.9f, 0.85f, 0.95f)
                                else -> Color(0.45f, 0.35f, 0.2f, 0.95f)
                            }
                            val label = when {
                                piece != null -> pieceText(piece)
                                pos in legalTargets -> "x"
                                else -> " "
                            }
                            Button(label) {
                                modifier
                                    .background(RoundRectBackground(bgColor, 2.dp))
                                    .margin(end = 3.dp, bottom = 3.dp)
                                    .onClick {
                                        handleBoardClick(pos)
                                    }
                            }
                        }
                    }
                }
            }
        }
    }
}
