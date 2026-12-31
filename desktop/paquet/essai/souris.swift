// Souris et clavier simulés pour essai-mac.sh : clic x y | molette n | touche code [cmd] [ctrl]
import CoreGraphics
import Foundation

let mots = CommandLine.arguments
func envoie(_ e: CGEvent?) { e?.post(tap: .cghidEventTap); usleep(60_000) }
switch mots[1] {
case "clic":
    let p = CGPoint(x: Double(mots[2])!, y: Double(mots[3])!)
    for t: CGEventType in [.mouseMoved, .leftMouseDown, .leftMouseUp] {
        envoie(CGEvent(mouseEventSource: nil, mouseType: t, mouseCursorPosition: p, mouseButton: .left))
    }
case "molette":
    // Au milieu de l'écran : la molette agit sous la souris.
    envoie(CGEvent(mouseEventSource: nil, mouseType: .mouseMoved, mouseCursorPosition: CGPoint(x: 540, y: 420), mouseButton: .left))
    for _ in 0..<Int(mots[2])! { envoie(CGEvent(scrollWheelEvent2Source: nil, units: .line, wheelCount: 1, wheel1: -10, wheel2: 0, wheel3: 0)) }
default:
    var drapeaux: CGEventFlags = []
    if mots.contains("cmd") { drapeaux.insert(.maskCommand) }
    if mots.contains("ctrl") { drapeaux.insert(.maskControl) }
    for bas in [true, false] {
        let e = CGEvent(keyboardEventSource: nil, virtualKey: CGKeyCode(mots[2])!, keyDown: bas)
        e?.flags = drapeaux
        envoie(e)
    }
}
