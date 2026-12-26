# 0025 – Versuche: ein paar Tage anders, verglichen mit den Tagen davor und danach

- **Status:** angenommen (ergänzt [ADR 0012](0012-challenges-therapy-phases.md), nutzt [ADR 0023](0023-standing-medication.md) und
  [ADR 0024](0024-evening-answer-usual-meals.md))
- **Datum:** 25.12.2026

## Kontext

Der Austest in Stufen ([ADR 0012](0012-challenges-therapy-phases.md)) sucht nach einer Reaktion in den Stunden nach einer Portion. Er
braucht dafür lückenlos erfasste Tage, 72 Stunden Ruhe je Stufe und ein Lebensmittel. Vieles passt nicht hinein: etwas mehrere Tage am
Stück essen und merken, dass die Energie sinkt oder die Nächte schlechter werden; ein Mittel für eine Woche dazunehmen, anders dosieren
oder weglassen; abends spazieren gehen. Dafür gibt es keine Uhrzeit und oft keine Reaktion, nur Tage, die anders sind als sonst.

Seit [ADR 0024](0024-evening-answer-usual-meals.md) sagt die Person jeden Abend mit zwei Tipps, wie der Tag war. Damit lassen sich Tage
vergleichen, ohne dass jemand alles aufschreibt.

## Entscheidung

**Ein Versuch ist: etwas, von einem Tag bis zu einem anderen.** Es gibt fünf Arten und einen Weg: ein Lebensmittel dazu (`FOOD`), ein
neues Mittel (`MEDICATION`), eine andere Dosis (`DOSE`), ein Mittel weglassen (`OMIT`), etwas im Alltag (`HABIT`). Tabelle `trials`.

- **Er zählt von selbst**, wie die Dauermedikation. Ein Lebensmittel gilt als gegessen, ohne dass Mahlzeiten entstehen; gesagt wird nur,
  an welchem Tag es anders war (`skippedDates`). Bei Mitteln kommt dazu, was die Dauermedikation weiß: ausgelassen, andere Dosis, doch
  genommen. Der Austest in Stufen bleibt für Lebensmittel, die man langsam steigern will.
- **Immer nur einer zur Zeit** (409 `trial_overlap`). Zwei zugleich lassen sich nicht trennen. Zwei dicht hintereinander auch schlecht;
  das sagt das Formular, verbietet es aber nicht.
- **Mit einem Mittel steht der Versuch neben der Dauermedikation und ändert deren Plan nie.** Dosis, Uhrzeiten und Rhythmus stehen im
  Versuch selbst. Welche Einnahmen ein Tag hat, folgt aus beidem (`StandingIntakes`): An den Versuchstagen zählt die andere Dosis, das neue
  Mittel oder nichts, an ausgelassenen Tagen und danach der Plan. Zurückzustellen gibt es nichts, auch nicht nach dem Beenden, Löschen
  oder Berichtigen. Ein neues Mittel darf an diesen Tagen noch nicht regelmäßig laufen, ein anders dosiertes oder weggelassenes muss an
  allen laufen (409 `trial_plan`).
- **Beginnen und beenden heißt ab jetzt.** Der Versuch merkt sich den Augenblick (`beginsAt`, `endsAt`): Was heute schon fällig war, gilt
  wie sonst, und was nach dem Beenden kommt, auch. Wer am Nachmittag wegen Beschwerden abbricht, nimmt am Abend wieder die übliche Dosis,
  und das Tagebuch muss das auch sagen. Ein so beendeter Versuch ist vorbei, das Urteil ist sofort möglich. War gestern der letzte Tag,
  geht das genauso.
- **Löschen** ist für Versuche, die es nie gab; mit einem neuen Mittel gehen auch die Notizen zu seinen Einnahmen. **Berichtigen** lässt
  sich alles, was die Person eingetragen hat. Kommen dabei Tage dazu oder geht es um etwas anderes, wird geprüft wie beim Start; muss eine
  Ärztin oder ein Arzt davon wissen, nennt die Absage die Gründe, und die Person kann es bestätigen. Die Dosis
  von damals zu berichtigen geht immer, egal wie der Plan inzwischen aussieht. Ausgelassene Tage merkt sich ein Versuch auch dann, wenn er
  sie gerade nicht hat: Wieder verlängert, sind sie wieder ausgelassen.

**Der Vergleich** (`TrialEvaluator`, reine Funktion in `core`, läuft auch am Handy; Einzelheiten in
[analysis.md](../analysis.md#versuche-anders-als-sonst)): Die Versuchstage und der Tag danach gegen bis zu 14 Tage davor und 14 danach, für
Energie, Durst, Nacht und Beschwerden. Wie groß so ein Unterschied von selbst wird, sagt der eigene Kalender: Dasselbe Muster von Tagen
wird an jede andere Stelle gelegt. Geurteilt wird über alle vier Anzeichen zusammen und, strenger, über jedes für sich. Mehrere Versuche
mit derselben Sache werden gemittelt. Fehlen Abendantworten, wird nur die Energie verglichen, und das Ergebnis sagt es.
- **Eingeordnet wird erst, wenn die Tage danach vorbei sind.** Sonst würde häufiges Nachsehen Fehlalarme erzeugen. Bis dahin stehen dort
  die Zahlen und der Tag, an dem es so weit ist. Ein neuer Versuch beendet die Zeit danach.
- **Er sagt, dass es anders war, nie warum.** Was sich in der Zeit noch geändert hat, steht dabei. Unter „kein klarer Unterschied“ steht
  immer, dass das noch nicht heißt, es werde vertragen: Ein einzelner Versuch übersieht einen mittleren Unterschied öfter, als er ihn
  findet.

- **War es an den Vergleichstagen genauso** (auch gegessen, dieselbe Dosis genommen), sagt das Ergebnis, an wie vielen: Dann sieht ein
  Unterschied kleiner aus, als er ist. Liegt ein anderer Versuch zu nah, heißt es „zu wenige Tage zum Vergleichen“, nicht „zu wenig
  eingetragen“.

**Das Urteil fällt nur der Mensch**, nach dem Ende, und zu jedem Versuch neu: verträglich, nicht verträglich, unklar; bei Mitteln und
Alltag besser, schlechter, kein Unterschied, unklar. In den Katalog kommt es erst auf Klick (`apply-verdict`).

**Sicherheit** ([ADR 0008](0008-safety-rules.md)): Gab es während eines Versuchs oder am Tag danach eine Reaktion ab Grad 3 oder
Beschwerden an Atemwegen oder Kreislauf, steht dort „Abbrechen und mit Ärztin/Arzt besprechen“, danach „Nur nach ärztlicher Rücksprache“,
und nichts lädt zum Wiederholen ein. Ein neuer Versuch damit verlangt eine frische Bestätigung (409 `safety_confirmation_required`). Bei
Lebensmitteln gilt das auch für alles, was der Austest kennt. Nie schlägt die App vor, was zu versuchen ist, nie eine Dosis. Versuche und
Austeste fragen dieselbe Klasse (`Safety`), damit keiner von beiden je nachlässiger ist.
- **Dieselbe Sache** ist dabei auch dasselbe Mittel in einer anderen Dosis; es wegzulassen ist etwas anderes. Dieselbe Sache ist auch, was
  im Katalog ein zweites Mal unter demselben Namen steht: Neu angelegt hätte sie sonst keine Vorgeschichte.
- **Entscheidend ist, wann es war**, nicht wann die Reaktion begann: Kommt in einer Reaktion, die schon vor dem Versuch begann,
  währenddessen Atemnot dazu, zählt sie. Ein leichtes Symptom kurz vor dem Beginn verdeckt nicht, was danach schwer wurde. Wann eine
  Reaktion Grad 3 erreicht hat, sagt niemand; sie zählt deshalb, solange sie dauert (ohne Ende sechs Stunden). Tags zu Atemwegen und
  Kreislauf zählen auch, wenn sie erst später eingetragen wurden: ohne Uhrzeit für den ganzen Tag, aber nicht für das, was erst nach dem
  Eintragen begann.
- **Eine Bestätigung gilt für eine Sache und für das, was die Person dabei gesehen hat**, nie für später. Das Formular zeigt die Gründe und
  schickt zurück, welche Einträge das waren und wie schwer (`known`, gespeichert als `safetyConfirmedFor`). Gibt es beim Speichern mehr, wird
  noch einmal gefragt, auch wenn die Anfrage erst Stunden später ankommt; auf Uhren kommt es dabei nicht an. Gedeckt ist außerdem, was da
  schon vorbei war und erst später eingetragen wird. Kommt danach etwas dazu oder wird eine Reaktion schlimmer, wird neu gefragt; wird ein
  Eintrag nur ergänzt, etwa um das Ende, nicht. Wird aus dem Versuch einer mit etwas anderem, wird auch neu gefragt.
- **Wer einen begonnenen Versuch erst später beginnen lässt**, wird auch nach dem gefragt, was an seinen bisherigen Tagen war. Sonst
  verschwände eine schwere Reaktion mit den Tagen, an denen sie war. Streicht die Person dagegen Tage am Ende, sagt sie, dass sie da schon
  aufgehört hatte: Zu fragen ist nichts, weil nichts mehr kommt, und eine Reaktion mehr als einen Tag danach gehört nicht dazu. Bei einem
  Lebensmittel zählt sie weiter, solange sie in den 72 Stunden nach einem seiner Tage lag.
- **Was vorausgeplant ist, beginnt nach so etwas nicht von selbst** (`HELD`): Nichts davon zählt, im Tagebuch steht warum, und die Person
  plant ihn mit einer Bestätigung neu oder sagt ihn ab. Sonst begänne ein vor Wochen geplanter Versuch, ohne dass jemand gefragt hätte.
- **Das wird einmal entschieden und steht dann in der Zeile** (`held`): mit jedem Eintrag, der etwas daran ändern kann, bis zum Ende des
  ersten Tages (oft steht ein schlimmer Abend erst am nächsten Morgen im Tagebuch). Danach bleibt es dabei. Wer Wochen später den Grad einer
  alten Reaktion berichtigt oder eine vergessene Mahlzeit nachträgt, macht einen begonnenen Versuch nicht ungeschehen, seine Seite sagt es
  dann; und einer, der nicht begonnen hat, zählt nicht plötzlich mit.
- **Einmal zurückgehalten, bleibt er es, bis die Person ihn neu plant**, also einen anderen Beginn wählt; dann wird gefragt wie beim Start,
  und von den Tagen davor zählt keiner. Von selbst hebt es niemand auf, auch nicht, wenn die Reaktion berichtigt wird: Handy und Server
  wissen nicht dasselbe. Austeste kennt nur der Server, und manches am Handy ist noch nicht abgeglichen. Dürfte jeder aufheben, was er
  selbst nicht begründen kann, begänne der Versuch doch.
- **Nur nachgetragen** wird ohne Bestätigung: Was war, war.

**Beide Seiten können alles** (API-Revision 6): `/api/trials` samt `/check`, `/{id}/report`, `/{id}/end`, `/{id}/days/{date}`,
`/{id}/verdict` und `/{id}/apply-verdict` liegen in `core` (`TrialService`) und gehen ohne Verbindung. Im Abgleich reist ein Versuch als
eine Zeile; ausgelassene Tage von beiden Seiten werden vereint, über alles andere entscheidet die Person. Zwei Angaben hängen an anderen und
werden nie für sich gefragt ([ADR 0022](0022-sync.md)): die Bestätigung an der Sache, `held` an der Sache und ihrem Beginn. Wer einen Versuch
neu plant, während die andere Seite den alten Beginn zurückhält, behält also recht. Nur wo beide denselben Beginn meinen, gilt
„zurückgehalten“, sobald eine Seite es sagt. Kommt die Sache von der einen und der Beginn von der anderen, zählt die Seite, deren Sache es
ist: Zu ihr gehört der Grund. Haben beide Seiten ohne Verbindung für dieselben Tage etwas gestartet, bleiben beide stehen, und es gilt der,
der später beginnt; jeder nennt den anderen. War es dieselbe Sache, zählen die Tage einmal.

Damit beide Seiten dieselben Gründe kennen, hört das Handy im Abgleich auch, wie es um die Austeste steht, obwohl nur das Web sie zeigt
und ändert ([ADR 0022](0022-sync.md)). Es fragt also selbst nach einer schweren Stufe, und was die Person bestätigt, ist auf beiden Seiten
genau das, was dort stand.

**Was die übrige Auswertung daraus macht:** Ein Versuchs-Lebensmittel zählt in der Auslöser-Suche wie gegessen, in der Mahlzeit um diese
Uhrzeit oder für sich; ohne Uhrzeit nur auf Tagesebene. Zu einem beobachteten Tag macht es keinen, und eine Stufe eines Austests ist nur,
was als Mahlzeit eingetragen wurde. Eine andere Einnahme im Versuch ist keine Therapieumstellung und bekommt kein Vorher/Nachher über
vier Wochen. Andere Vergleiche nennen den Versuch als Störfaktor. Geht ein Versuch direkt in eine Änderung über, weil die Person dabei
bleibt, gehören seine Tage in keines der beiden Fenster: „Vorher“ ist die Zeit davor. Das gilt auch, wenn die Änderung schon an seinem
letzten Tag beginnt oder mitten darin: „Nachher“ beginnt erst, wenn er vorbei ist. In den Arztbericht kommen nur Versuche mit Urteil, jeder
mit seinem eigenen; dazu bei den Medikamenten, wann eines im Versuch anders genommen wurde. Auch das Beiblatt zum Notfallausweis nennt, was
gerade wirklich genommen wird.

## Verworfen: den Plan für die Dauer des Versuchs umstellen

So war es geplant und zuerst gebaut: drei Phasen statt einer, danach wieder die alte. Der unabhängige Prüfdurchgang fand vier Wege, auf
denen der alte Plan nicht zurückkam oder zwei Versuche hintereinander ihn veränderten. Dazu kamen ausgelassene Tage, die als „andere
Dosis“ notiert werden mussten, und ein Abgleich über vier Zeilen statt einer. Neben dem Plan kann nichts davon passieren.

## Verworfen: bei jedem Lesen neu ausrechnen, ob ein geplanter Versuch beginnt

Zuerst wurde `HELD` abgeleitet wie alles andere hier. Das klang sauber und war falsch: Die Antwort hängt daran, was am ersten Tag bekannt
war, und das steht nirgends mehr, sobald jemand etwas berichtigt. Ein Prüfdurchgang ließ mit einer Korrektur am Grad einer Wochen alten
Reaktion einen laufenden Versuch verschwinden, samt seinen Einnahmen und dem Urteil, und umgekehrt einen abgesagten mitzählen. Was an
einem Tag entschieden wird, muss auch dort gespeichert werden. Nebenbei liest das Tagebuch dadurch viel schneller.

Der erste gespeicherte Entwurf hielt zurück und hob es wieder auf, je nachdem, was die Seite gerade wusste. Der nächste Durchgang zeigte,
wie Handy und Server sich dabei abwechselnd überstimmten, bis der Versuch nach einer schweren Reaktion doch begann. Seitdem hebt es nur die
Person auf. Danach reiste das Zurückhalten im Abgleich noch für sich allein und hielt auch einen Beginn an, den die Person inzwischen neu
gewählt hatte. Seitdem hängt es am Beginn, für den es entschieden wurde.

## Verworfen: an der Uhr ablesen, was bestätigt wurde

Zuerst hatte eine Bestätigung nur einen Zeitpunkt und deckte, was bis dahin war. Jeder Prüfdurchgang fand dazu neue Lücken: eine Handy-Uhr,
die nachgeht, eine Anfrage, die Stunden später noch einmal ankommt, ein Formular, das offen stand, ein Eintrag, der danach nur ergänzt
wurde. Was die Person gesehen hat, weiß aber nur das Formular. Seitdem sagt es das, und die Uhr spielt nur noch für Nachgetragenes eine Rolle.

## Verworfen: das Handy fragen lassen, ohne dass es den Grund kennt

Austeste kannte zuerst nur der Server. Hielt er deswegen einen Versuch zurück, wusste das Handy nicht, wonach es fragen sollte. Erst ergänzte
der Server in jeder Bestätigung, was er selbst bis dahin wusste, und deckte damit auch Reaktionen, die am Handy niemand gesehen hatte. Dann
sagte die Frage nur, dass es noch etwas gibt. Auch das hatte Lücken, denn ohne den Grund merkt das Handy bei einem neuen Versuch gar nicht,
dass zu fragen wäre. Beides versuchte zu umgehen, dass eine Seite zu wenig weiß; jetzt weiß sie es.

## Abweichungen vom freigegebenen Plan

- **Der Versuch stellt die Dauermedikation nicht um**, er steht daneben (siehe oben). Für die Person ist es dasselbe: Es zählt an diesen
  Tagen von selbst, und danach gilt wieder der alte Plan.
- **Der Maßstab braucht rund neun Wochen mit Antworten**, nicht sechs: Der Entwurf hatte nicht mitgezählt, dass die Tage des Versuchs und
  die beiden Seiten selbst Platz im Kalender brauchen. Wer dicht versucht, wartet länger.
- **Heute beenden wirkt sofort**, nicht erst ab morgen.
- **Kein laufender Versuch neben einem wartenden:** Beginnt der nächste, ist die Zeit nach dem vorigen vorbei, und er wird mit den Tagen
  verglichen, die es bis dahin gab.
- **Das Tagebuch sagt, wenn ein Versuch vorbei ist** und das Urteil noch fehlt, vier Wochen lang. Sonst erfährt es niemand.
- **Neues Lebensmittel oder Mittel gleich im Formular anlegen:** Wer etwas Neues versucht, hat es selten schon im Katalog.
- **Vergangene Versuche lassen sich nachtragen**, auch mit einem Mittel.
- In den Trends stehen Versuche als Band. Dabei fiel auf, dass Bänder in Balkendiagrammen verrutschten; das betraf auch die Austeste und
  ist behoben.

## Konsequenzen

- Was im Web gerade erst eingetragen wurde, weiß das Handy vor dem nächsten Abgleich nicht. Einen geplanten Versuch hält der Server dann
  zurück, sobald er davon hört. Einer, den die Person am Handy von heute an beginnt, hat begonnen; nach dem Abgleich steht auf beiden
  Seiten, dass es erst zu besprechen ist.
- Auf Reisen weiter östlich als der Server hat ein Tag am Handy schon begonnen, wenn er für den Server noch bevorsteht, und niemand sagt
  ihm, wo „um acht“ gemeint war. Das Handy warnt dort trotzdem ([ADR 0022](0022-sync.md)), das Web nicht, und wieder zu Hause sieht auch
  das Handy den Zusammenhang nicht mehr, wenn das Lebensmittel nicht als Verdacht eingetragen ist. Und eine schwere Reaktion am
  ersten Vormittag, die das Lebensmittel als Verdacht nennt, hält einen vorher geplanten Versuch noch zurück, obwohl er begonnen hat. „Erst
  mit Ärztin/Arzt besprechen“ steht dann richtig da, „nicht begonnen“ stimmt nicht. Eine Zeitzone je Versuch würde daran nichts ändern:
  Geplant wird meist zu Hause.
- Wer während einer schweren Reaktion etwas isst, wird bei einem Versuch damit gefragt, auch wenn sie schon vorher begonnen hatte. Lieber
  einmal zu oft gefragt.
- Wer versucht, weiß, dass er versucht. Erwartung färbt die Einschätzung am Abend; der Arztbericht sagt das dazu.
- Etwa zwei Versuche im Monat sind sinnvoll. Mehr Versuche lassen weniger Tage zum Vergleichen übrig, auch für alle anderen.
- Der Vergleich kennt nur ganze Tage. Was Stunden nach einer Portion passiert, zeigt weiter der Austest in Stufen und die Auslöser-Suche.
- Ältere Clients (API-Revision 5) sehen keine Versuche. Im Client-Modus kommen die Einnahmen eines Tages fertig vom Server, Dosis und
  Uhrzeiten stimmen also auch dort. Im Abgleich leitet das Handy sie selbst ab: Eine App, die noch keine Versuche kennt, zeigt an diesen
  Tagen den Plan, bis sie aktualisiert ist. Web und Auswertung betrifft das nicht.
- Wer nach dem Versuch bei der anderen Dosis bleibt, ändert die Dauermedikation selbst. Die App schlägt das nicht vor.
