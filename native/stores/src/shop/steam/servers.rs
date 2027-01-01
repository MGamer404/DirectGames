//! Servers that players run for a game: Steam's list of them (what its client shows as "Game Servers"), and what each
//! of them says itself. Steam only answers who is signed in.

use super::session::Session;
use crate::proto_wire::{Reader, Writer};
use crate::shop::{says, Res};
use serde_json::{json, Map, Value};
use std::collections::HashMap;
use std::net::{Ipv4Addr, SocketAddr, UdpSocket};
use std::path::Path;
use std::time::{Duration, Instant};

/// Games whose players meet on such servers: the game, the number its servers go by, and their folder's name.
/// (The separate Counter-Strike: Global Offensive plays on the servers of the old one.)
const GAMES: [(u32, u32, &str); 21] = [
    (4465480, 730, "csgo"), (10, 10, "cstrike"), (80, 80, "czero"), (240, 240, "cstrike"), (70, 70, "valve"), (20, 20, "tfc"), (30, 30, "dod"), (40, 40, "dmc"), (50, 50, "gearbox"), (60, 60, "ricochet"),
    (300, 300, "dod"), (320, 320, "hl2mp"), (360, 360, "hl1mp"), (440, 440, "tf"), (500, 500, "left4dead"), (550, 550, "left4dead2"), (4000, 4000, "garrysmod"), (222880, 222880, "insurgency"), (224260, 224260, "nmrih"), (362890, 362890, "bms"), (265630, 265630, "fof"),
];
pub fn has(app: u32) -> bool { GAMES.iter().any(|g| g.0 == app) }

/// What Steam is asked for: the number and the filter. The separate Counter-Strike's servers go by its own number or still
/// by the old one, which CS2 has, too: of those only the ones of the installed version will do.
fn wishes(app: u32, folder: &Path) -> Vec<(u32, String)> {
    let Some(&(own, by, dir)) = GAMES.iter().find(|g| g.0 == app) else { return vec![] };
    let mut all = vec![(own, format!("\\appid\\{own}"))];
    if own != by {
        let v = version(&folder.join(dir).join("steam.inf")).map(|v| format!("\\version_match\\{v}")).unwrap_or_default();
        all.push((by, format!("\\appid\\{by}\\gamedir\\{dir}{v}")));
    }
    all
}

/// "PatchVersion=1.38.8.1"
fn version(inf: &Path) -> Option<String> {
    let t = std::fs::read(inf).ok()?;
    String::from_utf8_lossy(&t).lines().filter_map(|l| l.split_once('=')).find(|(k, _)| k.trim().eq_ignore_ascii_case("PatchVersion")).map(|(_, v)| v.trim().to_string()).filter(|v| !v.is_empty() && v.chars().all(|c| c.is_ascii_digit() || c == '.'))
}

/// "servers", and under "asked" how each question went, for the log.
pub fn list(s: &Session, app: u32, folder: &Path) -> Res<Value> {
    let wishes = wishes(app, folder);
    if wishes.is_empty() { return Err(says("This game has no such servers")); }
    let (mut out, mut asked, mut wrong): (Vec<One>, Vec<String>, _) = (vec![], vec![], None);
    for (number, filter) in wishes {
        match s.service("GameServers.MasterServerQuery#1", question(number, &filter)) {
            Ok(a) => match read(&a) {
                Some((all, said)) => { asked.push(format!("{number} {filter}: {} servers, {} bytes {said}", all.len(), a.len())); out.extend(all.into_iter().filter(|o| !o.at.is_empty())); }
                None => asked.push(format!("{number} {filter}: {} bytes that cannot be read", a.len())),
            },
            Err(e) => { asked.push(format!("{number} {filter}: {}", e)); wrong = Some(e); }
        }
    }
    if let (true, Some(e)) = (out.is_empty(), wrong) { return Err(e); }
    let servers: Vec<Value> = out.into_iter().map(|o| json!({ "at": o.at, "join": o.join, "name": o.name, "map": o.map, "players": o.players, "bots": o.bots, "max": o.max, "ms": o.ms, "secure": o.flags & 2 != 0, "locked": o.flags & 16 != 0, "friends": o.friends })).collect();
    Ok(json!({ "servers": servers, "asked": asked }))
}

fn question(app: u32, filter: &str) -> Vec<u8> {
    let (mut q, mut out) = (vec![], vec![]);
    let mut w = Writer::new(&mut q);
    // 255: from everywhere.
    w.uint32_field(1, app); w.uint32_field(3, 255); w.string_field(4, filter); w.uint32_field(5, 5000);
    let mut w = Writer::new(&mut out);
    w.uint32_field(1, app); w.submessage_field(2, &q);
    out
}

#[derive(Default, Clone, Debug)]
struct One { at: String, join: String, name: String, map: String, players: u32, bots: u32, max: u32, flags: u32, ms: u32, friends: u32 }

/// Names and maps stand in one list of texts; a server only has their numbers. What a server does not say is as in `usual`.
/// Beside them what Steam has to say, if it is not content.
fn read(answer: &[u8]) -> Option<(Vec<One>, String)> {
    let mut r = Reader::new(answer);
    let mut inner: &[u8] = &[];
    while let Some(t) = r.next_tag() { if t.field_number == 1 { inner = r.bytes()?; } else if !r.skip(t.wire_type) { return None; } }
    let (mut all, mut usual, mut texts, mut said) = (vec![], None, vec![], String::new());
    let mut r = Reader::new(inner);
    while let Some(t) = r.next_tag() {
        match t.field_number { 1 => all.push(r.bytes()?), 2 => said = r.string()?, 3 => usual = Some(r.bytes()?), 4 => texts.push(r.string()?), _ => if !r.skip(t.wire_type) { return None; } }
    }
    if !r.ok() { return None; }
    let mut base = One::default();
    if let Some(u) = usual { one(u, &mut base, &texts)?; }
    Some((all.into_iter().map(|b| { let mut o = base.clone(); one(b, &mut o, &texts)?; Some(o) }).collect::<Option<_>>()?, said))
}

fn one(b: &[u8], o: &mut One, texts: &[String]) -> Option<()> {
    let mut r = Reader::new(b);
    let (mut ip, mut ask, mut play) = (None, 0, 0);
    let text = |n: u32| texts.get(n as usize).cloned().unwrap_or_default();
    while let Some(t) = r.next_tag() {
        match t.field_number {
            1 => ip = ip.or(r.u32()),
            2 => ask = r.u32()?,
            4 => { let mut a = Reader::new(r.bytes()?); while let Some(t) = a.next_tag() { if t.field_number == 1 { ip = a.fixed32(); } else if !a.skip(t.wire_type) { break; } } }
            8 => o.players = r.u32()?,
            9 => play = r.u32()?,
            11 => o.flags = r.u32()?,
            13 => o.max = r.u32()?,
            14 => o.bots = r.u32()?,
            18 => o.map = r.string()?,
            19 => o.map = text(r.u32()?),
            20 => o.name = r.string()?,
            21 => o.name = text(r.u32()?),
            35 => o.friends = r.u32()?,
            36 => o.ms = r.u32()?,
            _ => if !r.skip(t.wire_type) { return None; }
        }
    }
    if let Some(ip) = ip.filter(|&i| i != 0) {
        let ip = Ipv4Addr::from(ip);
        if ask == 0 { ask = play; }
        if play == 0 { play = ask; }
        if ask > 0 { (o.at, o.join) = (format!("{ip}:{ask}"), format!("{ip}:{play}")); }
    }
    Some(())
}

// ---- what a server says itself

const ASK: &[u8] = b"\xff\xff\xff\xffTSource Engine Query\0";

/// Time and players of these servers, as they say it now. Who does not answer is not in it.
pub fn now(at: &[String], wait: Duration) -> Value {
    let there: Vec<SocketAddr> = at.iter().filter_map(|a| a.parse().ok()).collect();
    let Ok(socket) = UdpSocket::bind((Ipv4Addr::UNSPECIFIED, 0)) else { return json!({}) };
    let (mut asked, mut out, mut b): (HashMap<SocketAddr, Instant>, Map<String, Value>, _) = (HashMap::new(), Map::new(), [0u8; 4096]);
    let began = Instant::now();
    let mut next = 0;
    let mut last = Instant::now();
    while out.len() < there.len() && last.elapsed() < wait && began.elapsed() < wait * 4 {
        // A few at a time: a flood would make the times worse than they are.
        for a in there.iter().skip(next).take(4) { asked.insert(*a, Instant::now()); let _ = socket.send_to(ASK, a); last = Instant::now(); }
        next += 4;
        let _ = socket.set_read_timeout(Some(Duration::from_millis(if next < there.len() { 4 } else { 50 })));
        while let Ok((n, from)) = socket.recv_from(&mut b) {
            let (b, Some(sent)) = (&b[..n], asked.get(&from).copied()) else { continue };
            // First it wants its own number back, to see that we are where we say.
            if b.len() >= 9 && b[4] == b'A' { let mut q = ASK.to_vec(); q.extend(&b[5..9]); asked.insert(from, Instant::now()); let _ = socket.send_to(&q, from); last = Instant::now(); }
            else if let Some(mut v) = said(b) { v["ms"] = json!(sent.elapsed().as_millis() as u64); out.insert(from.to_string(), v); asked.remove(&from); }
        }
    }
    Value::Object(out)
}

/// The answer of Source servers ("I") and of the older ones ("m" is not used any more).
fn said(b: &[u8]) -> Option<Value> {
    if b.get(..5)? != b"\xff\xff\xff\xffI" { return None; }
    let mut rest = b.get(6..)?;
    let mut word = || { let n = rest.iter().position(|&c| c == 0)?; let w = String::from_utf8_lossy(&rest[..n]).into_owned(); rest = &rest[n + 1..]; Some(w) };
    let (name, map, _, _) = (word()?, word()?, word()?, word()?);
    let n = rest.get(..9)?;
    Some(json!({ "name": name, "map": map, "players": n[2], "max": n[3], "bots": n[4], "locked": n[7] != 0, "secure": n[8] != 0 }))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_list_is_read_with_its_texts_and_what_is_usual() {
        let (mut a, mut b, mut u, mut inner, mut out) = (vec![], vec![], vec![], vec![], vec![]);
        let mut ip = vec![]; Writer::new(&mut ip).fixed32_field(1, u32::from(Ipv4Addr::new(155, 117, 117, 76)));
        let mut w = Writer::new(&mut a); w.uint32_field(2, 27215); w.submessage_field(4, &ip); w.uint32_field(8, 12); w.uint32_field(9, 27216); w.uint32_field_force(19, 0); w.uint32_field(21, 1); w.uint32_field(11, 7); w.uint32_field(36, 38);
        let mut w = Writer::new(&mut b); w.uint32_field(1, u32::from(Ipv4Addr::new(1, 2, 3, 4))); w.uint32_field(2, 27015); w.string_field(18, "de_nuke"); w.string_field(20, "own"); w.uint32_field(13, 32); w.uint32_field(14, 2);
        let mut w = Writer::new(&mut u); w.uint32_field(13, 64); w.uint32_field(11, 2);
        let mut w = Writer::new(&mut inner); w.submessage_field(1, &a); w.submessage_field(1, &b); w.submessage_field(3, &u); w.string_field(4, "de_dust2"); w.string_field(4, "Optix-9");
        Writer::new(&mut out).submessage_field(1, &inner);
        let (all, said) = read(&out).unwrap();
        assert_eq!(said, "");
        assert_eq!((all[0].at.as_str(), all[0].join.as_str(), all[0].map.as_str(), all[0].name.as_str()), ("155.117.117.76:27215", "155.117.117.76:27216", "de_dust2", "Optix-9"));
        assert_eq!((all[0].players, all[0].max, all[0].flags, all[0].ms), (12, 64, 7, 38));
        assert_eq!((all[1].at.as_str(), all[1].join.as_str(), all[1].map.as_str(), all[1].max, all[1].bots, all[1].flags), ("1.2.3.4:27015", "1.2.3.4:27015", "de_nuke", 32, 2, 2));
        assert!(read(&[]).unwrap().0.is_empty());
        assert!(read(&out[..out.len() - 3]).is_none());
    }

    #[test]
    fn only_servers_of_the_installed_version() {
        let d = crate::shop::testing::folder("servers");
        let old = |v: &str| vec![(4465480, "\\appid\\4465480".to_string()), (730, format!("\\appid\\730\\gamedir\\csgo{v}"))];
        assert_eq!(wishes(4465480, &d), old(""));
        std::fs::create_dir_all(d.join("csgo")).unwrap();
        std::fs::write(d.join("csgo/steam.inf"), "PatchVersion=1.38.8.1\r\nProductName=csgo\r\n").unwrap();
        assert_eq!(wishes(4465480, &d), old("\\version_match\\1.38.8.1"));
        assert_eq!(wishes(240, &d), vec![(240, "\\appid\\240".to_string())]);
        assert!(wishes(1, &d).is_empty());
        assert!(has(550) && !has(570));
    }

    #[test]
    fn servers_tell_their_players_after_a_number_of_theirs() {
        let u = UdpSocket::bind("127.0.0.1:0").unwrap();
        let at = u.local_addr().unwrap().to_string();
        std::thread::spawn(move || { let mut b = [0u8; 200]; while let Ok((n, from)) = u.recv_from(&mut b) {
            let a: Vec<u8> = if n == ASK.len() { b"\xff\xff\xff\xffA\x01\x02\x03\x04".to_vec() } else { assert_eq!(&b[n - 4..n], [1, 2, 3, 4]); b"\xff\xff\xff\xffI\x11A name\0de_dust2\0csgo\0CS\0\xda\x02\x0c\x40\x02dl\x00\x011.38.8.1\0".to_vec() };
            let _ = u.send_to(&a, from);
        } });
        let silent = UdpSocket::bind("127.0.0.1:0").unwrap();
        let r = now(&[at.clone(), silent.local_addr().unwrap().to_string(), "nonsense".into()], Duration::from_millis(300));
        assert_eq!(r.as_object().unwrap().len(), 1);
        assert_eq!((&r[&at]["name"], &r[&at]["map"], &r[&at]["players"], &r[&at]["max"], &r[&at]["bots"], &r[&at]["secure"], &r[&at]["locked"]), (&json!("A name"), &json!("de_dust2"), &json!(12), &json!(64), &json!(2), &json!(true), &json!(false)));
    }
}
