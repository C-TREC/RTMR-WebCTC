package pages

import components.Header
import components.map.*
import emotion.styled.styled
import js.objects.unsafeJso
import kotlinx.browser.window
import module.panzoom
import mui.material.Box
import mui.material.CssBaseline
import mui.material.List
import mui.material.Paper
import mui.system.sx
import org.webctc.common.types.rail.LargeRailData
import org.webctc.common.types.signal.SignalData
import org.webctc.common.types.trains.FormationData
import org.webctc.common.types.waypoint.WayPoint
import react.*
import react.dom.svg.ReactSVG.g
import react.dom.svg.ReactSVG.svg
import utils.useIntervalListData
import utils.useListData
import utils.useListDataWithWebsocket
import web.cssom.*
import web.svg.SVGElement
import kotlin.math.abs
import kotlin.math.min
import kotlin.time.Duration.Companion.seconds

val interval = 3.seconds

external interface RailLayerProps : Props {
    var railList: List<LargeRailData>
}

private val RailLayer = memo(FC<RailLayerProps> { props ->
    g {
        stroke = "white"
        props.railList.forEach { rail ->
            WRail {
                key = Key(rail.pos.toString())
                largeRailData = rail
            }
        }
    }
})

external interface SignalLayerProps : Props {
    var signalList: List<SignalData>
}

private val SignalLayer = memo(FC<SignalLayerProps> { props ->
    g {
        stroke = "lightgray"
        strokeWidth = 0.5
        props.signalList.groupBy { "${it.pos.x},${it.pos.z}-${it.rotation}" }
            .forEach { (groupId, signals) ->
                WSignalGroup {
                    key = Key(groupId)
                    this.signals = signals
                }
            }
    }
})

external interface FormationLayerProps : Props {
    var formationList: List<FormationData>
}

private val FormationLayer = memo(FC<FormationLayerProps> { props ->
    g {
        props.formationList.filter { it.controlCar != null }.forEach { formation ->
            WFormation {
                key = Key(formation.id.toString())
                this.formation = formation
            }
        }
    }
})

external interface WayPointLayerProps : Props {
    var waypointList: List<WayPoint>
    var scale: Double
}

private val WayPointLayer = memo(FC<WayPointLayerProps> { props ->
    g {
        props.waypointList.forEach { waypoint ->
            WWayPoint {
                key = Key(waypoint.identifyName)
                wayPoint = waypoint
                scale = min(props.scale, 4.0)
            }
        }
    }
})

val MapView = FC {
    val railList by useListDataWithWebsocket<LargeRailData>("/api/rails", "/api/rails/ws") { a, b ->
        a.pos == b.pos
    }
    val signalList by useIntervalListData<SignalData>("api/signals", interval)
    val formationList by useIntervalListData<FormationData>("api/formations", interval)
    val waypointList by useListData<WayPoint>("api/waypoints")

    val panzoomInstanceRef = useRef<dynamic>(null)

    var targetingFormationId by useState<Long?>(null)

    val targetingFormation = useMemo(formationList, targetingFormationId) {
        formationList.find { it.id == targetingFormationId }
    }

    val mtxRef = useRef<SVGElement>()

    var scale by useState(1.0)
    val scaleRef = useRef(1.0)

    useEffectOnce {
        val mtx = mtxRef.current!!
        val instance = panzoom(mtx, unsafeJso { smoothScroll = false })
        instance.on("transform") { e: dynamic ->
            val nextScale = e.getTransform().scale.toString().toDouble()
            if (abs(nextScale - (scaleRef.current ?: 1.0)) > 0.000001) {
                scaleRef.current = nextScale
                scale = nextScale
            }
            return@on {}
        }
        panzoomInstanceRef.current = instance
        return@useEffectOnce
    }

    useEffect(targetingFormation) {
        val pos = targetingFormation?.controlCar?.pos ?: return@useEffect
        val currentScale = scaleRef.current ?: 1.0
        panzoomInstanceRef.current?.smoothMoveTo(
            -pos.x * currentScale + window.innerWidth / 2,
            -pos.z * currentScale + (window.innerHeight - 66.0) / 2
        )
        return@useEffect
    }

    CssBaseline {}

    Box {
        sx {
            height = 100.vh
            display = Display.flex
            flexDirection = FlexDirection.column
        }

        Header {}

        Box {
            sx {
                flex = number(1.0)
                display = Display.flex
                flexDirection = FlexDirection.rowReverse
            }
            Box {
                sx {
                    height = 100.pct
                    position = Position.relative
                    display = Display.flex
                    flexDirection = FlexDirection.rowReverse
                }

                Box {
                    sx {
                        position = Position.absolute
                        width = 30.vw
                        height = 100.pct
                        borderRadius = 16.px
                        padding = 16.px
                    }
                    Paper {
                        sx {
                            backgroundColor = Color("rgba(255,255,255,0.4)")
                            height = 100.pct
                            overflow = Auto.auto
                        }
                        List {
                            disablePadding = true
                            formationList.forEach { formation ->
                                ListItemFormation {
                                    key = Key(formation.id.toString())
                                    this.formation = formation
                                    this.waypointList = waypointList
                                    this.onClick = {
                                        targetingFormationId = if (targetingFormationId == it.id) null else it.id
                                    }
                                    this.selected = targetingFormationId == formation.id
                                }
                            }
                        }
                    }
                }
            }

            MapSVG {
                g {
                    ref = mtxRef
                    RailLayer { this.railList = railList }
                    SignalLayer { this.signalList = signalList }
                    FormationLayer { this.formationList = formationList }
                    WayPointLayer {
                        this.waypointList = waypointList
                        this.scale = scale
                    }
                }
            }
        }
    }
}

val MapSVG = svg.styled {
    flex = number(1.0)
    backgroundColor = Color("darkslategray")
}
