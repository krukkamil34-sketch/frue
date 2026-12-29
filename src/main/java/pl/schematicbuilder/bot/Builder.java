package pl.schematicbuilder.bot;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.FallingBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.toast.SystemToast;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.property.Property;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import pl.schematicbuilder.BuildConfig;
import pl.schematicbuilder.core.Grid;
import pl.schematicbuilder.core.PathFinder;
import pl.schematicbuilder.core.SupportFinder;
import pl.schematicbuilder.core.Transform;
import pl.schematicbuilder.plan.BlockRules;
import pl.schematicbuilder.plan.BlockRules.Kind;
import pl.schematicbuilder.plan.BlockRules.Status;
import pl.schematicbuilder.plan.PlacedSchematic;

import java.util.*;
import java.util.function.Function;

/** Mózg bota: pilnuje kolejności, wybiera następny blok, prowadzi do niego postać i sprawdza wynik. */
public final class Builder {
    public enum State { IDLE, RUNNING, PAUSED, WAITING, FINISHED }

    public enum Phase {
        SCAN("Analiza"), CLEAR("Czyszczenie terenu"), BUILD("Budowa"), CLEANUP("Zbieranie rusztowań");
        public final String label;
        Phase(String label) { this.label = label; }
    }

    private enum Action { PLACE, STACK, USE, BREAK }

    private enum Step { SELECT, PATH, MOVE, ACT }

    private record Task(BlockPos pos, Action action, BlockState wanted, Item item, boolean scaffold) {}

    private static final int MAX_TRIES = 10;
    /** Ile razy po sprzątaniu wolno wrócić do poprawek. */
    private static final int MAX_ROUNDS = 5;

    private final MinecraftClient mc = MinecraftClient.getInstance();
    private final BuildConfig config;
    private final Backpack backpack;
    private final Body body = new Body(() -> pause("Przejąłeś sterowanie - budowa wstrzymana"));
    private final Hands hands;
    private final Walker walker;

    public PlacedSchematic plan;
    private State state = State.IDLE;
    private Phase phase = Phase.SCAN;
    private Step step = Step.SELECT;
    private String message = "";

    private BitSet done = new BitSet();
    private int total, scanIndex;
    private boolean scanned;
    private int layer;
    private final Set<Long> current = new LinkedHashSet<>(), deferred = new LinkedHashSet<>();
    /** Bloki, z których bot zrezygnował, z powodem. */
    private final Map<Long, String> abandoned = new LinkedHashMap<>();
    private boolean secondChance;
    private final Map<Long, Integer> tries = new HashMap<>();
    /** Bloki postawione w tej sesji - jeśli znikną, to cofnął je serwer albo ktoś je zniszczył. */
    private final Set<Long> confirmed = new HashSet<>();
    private final LinkedHashSet<Long> scaffolds = new LinkedHashSet<>();
    private final ArrayDeque<BlockPos> supports = new ArrayDeque<>();
    private long supportFor;
    /** Własne przebicia do załatania oraz liczba sprawdzonych podpór dla bloków kierunkowych. */
    private final LinkedHashSet<Long> dug = new LinkedHashSet<>();
    private final Set<Long> opened = new HashSet<>();
    private final Map<Long, Integer> supportTries = new HashMap<>();
    private int cleanupBudget;
    /** Miejsca, z których wykonanie zadania się nie udało - następnym razem bot stanie gdzie indziej. */
    private final Map<Long, Set<Long>> badStands = new HashMap<>();
    private final Set<Item> missing = new LinkedHashSet<>();
    private final LinkedHashSet<String> problems = new LinkedHashSet<>();
    private int changes, changesAtRetry, rounds, rollbacks, placed, ticks, waitTicks;
    private final ArrayDeque<Long> pace = new ArrayDeque<>();
    /** Zadanie wzięte w locie bez dolatywania - gdy blok zniknie z oczu, to nie jest nieudana próba. */
    private boolean fromHere;
    private int passing;
    /** Do tego ticka bot chodzi zamiast latać: w miejscach o wysokości dwóch kratek lot jest zbyt nieprecyzyjny. */
    private int walkUntil;
    private Task task;
    private PathFinder search;
    private ShulkerRun shulkers;
    private WorldGrid grid;
    private int gridTick = -1;
    private BlockPos home = BlockPos.ORIGIN;
    private String world = "", dimension = "";
    private boolean pauseOnLostFocus, focusChanged, frozen;

    public Builder(BuildConfig config) {
        this.config = config;
        backpack = new Backpack(config);
        hands = new Hands(body, backpack, config);
        walker = new Walker(body, hands, backpack, config, this::grid, this::scaffoldAdded, this::dugThrough);
    }

    private void scaffoldAdded(BlockPos p) {
        scaffolds.add(p.asLong());
        if (phase == Phase.CLEANUP) cleanupBudget--;
    }

    /** Bot przebił się przez blok, żeby przejść. Jeśli był ze schematu, trzeba go odtworzyć. */
    private void dugThrough(BlockPos p) {
        if (!scaffolds.remove(p.asLong()) && plan.wanted(p) != null) {
            done.clear(plan.index(p));
            dug.add(p.asLong());
        }
        changes++;
    }

    // ---------------------------------------------------------------- sterowanie

    public State state() { return state; }
    public boolean active() { return state == State.RUNNING || state == State.WAITING; }
    public Phase phase() { return phase; }
    public String message() { return message; }
    public Backpack backpack() { return backpack; }

    public void setPlan(PlacedSchematic p) {
        if (state != State.IDLE) stop();
        plan = p;
        resetProgress();
        plan.setSkip(config.skipBlocks);
        message = "Schemat wczytany";
    }

    /** Po zmianie miejsca, obrotu lub fragmentu dotychczasowy postęp nie ma sensu. */
    public void resetProgress() {
        done = new BitSet();
        total = placed = rounds = rollbacks = 0;
        scaffolds.clear();
        problems.clear();
        state = State.IDLE;
        restartScan();
    }

    private void restartScan() {
        phase = Phase.SCAN;
        step = Step.SELECT;
        scanIndex = 0;
        scanned = false;
        current.clear();
        deferred.clear();
        abandoned.clear();
        secondChance = false;
        tries.clear();
        confirmed.clear();
        supports.clear();
        dug.clear();
        badStands.clear();
        supportTries.clear();
        opened.clear();
        missing.clear();
        task = null;
        search = null;
        shulkers = null;
        changes = changesAtRetry = 0;
        pace.clear();
    }

    public void start() {
        if (plan == null || mc.player == null || active()) return;
        if (mc.player.isSpectator()) {
            message = "W trybie widza nie da się budować";
            return;
        }
        int top = plan.origin().getY() + plan.maxY, low = plan.origin().getY() + plan.minY;
        if (top > mc.world.getTopYInclusive() || low < mc.world.getBottomY()) {
            message = "Budowla wychodzi poza wysokość świata - przesuń ją";
            return;
        }
        if (state == State.PAUSED && (!world.equals(ProjectStore.worldId()) || !dimension.equals(ProjectStore.dimension()))) {
            message = "Ten projekt jest z innego świata lub wymiaru";
            return;
        }
        if (state == State.FINISHED) {
            problems.clear();
            rounds = 0;
        }
        world = ProjectStore.worldId();
        dimension = ProjectStore.dimension();
        home = mc.player.getBlockPos();
        gridTick = -1;
        rollbacks = 0;
        if (mc.player.getAbilities().flying && !mayFly()) {
            mc.player.getAbilities().flying = false;
            mc.player.sendAbilitiesUpdate();
        }
        body.turnSpeed = mc.player.getAbilities().creativeMode ? 180 : config.precise ? 25 : 60;
        walkUntil = 0;
        restartScan(); // świat mógł się zmienić, więc zawsze zaczynamy od sprawdzenia
        pauseOnLostFocus = mc.options.pauseOnLostFocus;
        mc.options.pauseOnLostFocus = false; // inaczej przełączenie okna zatrzymałoby budowę
        focusChanged = true;
        state = State.RUNNING;
        message = "Analizuję konstrukcję...";
    }

    public void pause(String why) {
        if (!active()) return;
        state = State.PAUSED;
        message = why;
        letGo();
        save();
        say(why);
    }

    public void stop() {
        boolean was = state != State.IDLE;
        letGo();
        if (was) save();
        state = State.IDLE;
        restartScan();
        message = was ? "Zatrzymano. Postęp zapisany." : "";
    }

    private void letGo() {
        hands.reset();
        Aim.hover = false;
        body.release();
        step = Step.SELECT;
        task = null;
        search = null;
        if (shulkers != null) {
            problem("Przerwano przy shulkerze - sprawdź miejsce " + shulkers.spot().toShortString());
            shulkers = null;
        }
        if (focusChanged) {
            mc.options.pauseOnLostFocus = pauseOnLostFocus;
            focusChanged = false;
        }
    }

    /** Wyjście ze świata. */
    public void disconnected() {
        if (active()) {
            state = State.PAUSED;
            message = "Wznów, gdy wrócisz do świata";
            letGo();
        }
    }

    private void say(String text) {
        if (mc.player != null) mc.player.sendMessage(Text.literal("[SchematicBuilder] " + text), false);
    }

    private void problem(String text) {
        if (problems.size() < 200) problems.add(text);
    }

    // ---------------------------------------------------------------- zapis

    public void save() {
        if (plan == null || mc.player == null || world.isEmpty()) return;
        ProjectStore.Project p = new ProjectStore.Project();
        p.file = plan.file;
        p.world = world;
        p.dimension = dimension;
        p.width = plan.raw.width;
        p.height = plan.raw.height;
        p.length = plan.raw.length;
        p.x = plan.origin().getX();
        p.y = plan.origin().getY();
        p.z = plan.origin().getZ();
        p.turns = plan.transform().quarterTurns();
        p.flipX = plan.transform().flipX();
        p.flipZ = plan.transform().flipZ();
        p.region = new int[]{plan.minX, plan.minY, plan.minZ, plan.maxX, plan.maxY, plan.maxZ};
        p.done = Base64.getEncoder().encodeToString(done.toByteArray());
        p.scaffolds = scaffolds.stream().mapToLong(Long::longValue).toArray();
        p.player = new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()};
        p.placed = placed;
        p.problems = new ArrayList<>(problems());
        ProjectStore.save(p);
    }

    /** Odtwarza zapisany projekt; plan musi być wczytany z tego samego pliku. */
    public String restore(ProjectStore.Project p, PlacedSchematic loaded) {
        if (loaded.raw.width != p.width || loaded.raw.height != p.height || loaded.raw.length != p.length) {
            return "Plik schematu zmienił się od ostatniego razu";
        }
        setPlan(loaded);
        loaded.setTransform(new Transform(p.turns, p.flipX, p.flipZ));
        loaded.setOrigin(new BlockPos(p.x, p.y, p.z));
        loaded.minX = clamp(p.region[0], loaded.width());
        loaded.minY = clamp(p.region[1], loaded.height());
        loaded.minZ = clamp(p.region[2], loaded.length());
        loaded.maxX = clamp(p.region[3], loaded.width());
        loaded.maxY = clamp(p.region[4], loaded.height());
        loaded.maxZ = clamp(p.region[5], loaded.length());
        try {
            if (p.done != null) done = BitSet.valueOf(Base64.getDecoder().decode(p.done));
        } catch (IllegalArgumentException ignored) {
            done = new BitSet(); // świat i tak zostanie przejrzany od nowa
        }
        if (p.scaffolds != null) for (long s : p.scaffolds) scaffolds.add(s);
        placed = p.placed;
        world = p.world == null ? "" : p.world;
        dimension = p.dimension == null ? "" : p.dimension;
        state = State.PAUSED;
        String at = p.player == null || p.player.length != 3 ? "" : String.format(Locale.ROOT, " Ostatnio stałeś przy %.0f %.0f %.0f.", p.player[0], p.player[1], p.player[2]);
        message = "Projekt wczytany." + at;
        return null;
    }

    private static int clamp(int v, int size) { return Math.max(0, Math.min(size - 1, v)); }

    // ---------------------------------------------------------------- statystyki

    public int total() { return total; }
    public int doneCount() { return Math.min(total, done.cardinality()); }
    public double percent() { return total == 0 ? 0 : 100.0 * doneCount() / total; }
    public int layer() { return layer; }
    public Set<Item> missing() { return missing; }
    public Collection<String> problems() {
        List<String> out = new ArrayList<>(problems);
        out.addAll(abandoned.values());
        return out;
    }
    public BlockPos target() { return task == null ? null : task.pos; }
    public BitSet done() { return done; }

    public ItemStack currentItem() {
        return task == null || task.item == null ? ItemStack.EMPTY : new ItemStack(task.item);
    }

    /** Sekundy do końca albo -1, gdy za wcześnie na szacunek. */
    public long eta() {
        if (pace.size() < 5) return -1;
        double seconds = (System.currentTimeMillis() - pace.peekFirst()) / 1000.0;
        return Math.round(seconds / pace.size() * (total - doneCount()));
    }

    // ---------------------------------------------------------------- pętla

    public void tick() {
        if (!active()) return;
        if (mc.player == null || mc.world == null) {
            disconnected();
            return;
        }
        if (!dimension.equals(ProjectStore.dimension())) {
            pause("Zmieniłeś wymiar - budowa wstrzymana");
            return;
        }
        if (mc.player.isDead()) {
            pause("Postać zginęła - wróć na budowę i wznów");
            return;
        }
        if (mc.player.getHealth() <= 6 && !mc.player.getAbilities().creativeMode) {
            pause("Mało zdrowia - budowa wstrzymana");
            return;
        }
        if (mc.isPaused()) { // menu gry w singleplayer zatrzymuje świat, więc i bota
            if (!frozen) save();
            frozen = true;
            return;
        }
        frozen = false;
        ticks++;
        backpack.tick();
        hands.tick();
        boolean wasFlying = Aim.hover;
        Aim.hover = mayFly();
        if (wasFlying && !Aim.hover && mc.player.getAbilities().flying) {
            mc.player.getAbilities().flying = false;
            mc.player.sendAbilitiesUpdate();
        }
        if (wasFlying != Aim.hover && step != Step.SELECT) { // zmiana trybu gry w trakcie - trasa jest nieaktualna
            hands.reset();
            step = Step.SELECT;
            task = null;
        }
        scan();
        if (ticks % (plan.raw.volume() > 2_000_000 ? 1200 : 200) == 0) save();
        if (phase == Phase.SCAN) {
            body.stop(false);
            if (scanned) {
                phase = config.clearArea ? Phase.CLEAR : Phase.BUILD;
                layer = config.clearArea ? plan.maxY : plan.minY;
                loadLayer();
                message = "";
            }
            return;
        }
        if (state == State.WAITING) {
            body.stop(false);
            if (++waitTicks % 20 == 0 && missing.stream().anyMatch(backpack::has)) {
                missing.clear();
                state = State.RUNNING;
                message = "";
            }
            return;
        }
        if (shulkers != null) {
            Hands.Result r = shulkers.tick();
            if (r == Hands.Result.FAIL) {
                String why = shulkers.problem;
                shulkers = null;
                problem(why);
                pause(why);
            } else if (r == Hands.Result.OK) shulkers = null;
            return;
        }
        if (Aim.hover && !body.keepFlying()) return; // najpierw start z ziemi
        // W kreatywnym kolejne etapy idą w tym samym ticku, żeby stawiać nawet jeden blok na tick.
        for (int i = 0; i < (Aim.hover ? 4 : 1); i++) {
            Step before = step;
            switch (step) {
                case SELECT -> select();
                case PATH -> path();
                case MOVE -> move();
                case ACT -> act();
            }
            if (state != State.RUNNING || step == before) break;
        }
    }

    private boolean mayFly() {
        return ticks >= walkUntil && config.creativeFly && mc.player.getAbilities().creativeMode && mc.player.getAbilities().allowFlying;
    }

    private WorldGrid grid() {
        if (gridTick != ticks || grid == null) {
            gridTick = ticks;
            BlockPos a = plan.world(plan.minX, plan.minY, plan.minZ), b = plan.world(plan.maxX, plan.maxY, plan.maxZ);
            int d = config.maxDistance;
            Box bounds = new Box(Math.min(a.getX(), home.getX()) - d, mc.world.getBottomY(), Math.min(a.getZ(), home.getZ()) - d,
                    Math.max(b.getX(), home.getX()) + d, mc.world.getTopYInclusive() + 3, Math.max(b.getZ(), home.getZ()) + d);
            // Przy sprzątaniu liczba nowych rusztowań jest ograniczona, żeby praca zawsze się skończyła.
            boolean scaffolding = (phase != Phase.CLEANUP || cleanupBudget > 0) && backpack.scaffold() != null;
            grid = new WorldGrid(mc.world, bounds, scaffolds, scaffolding,
                    // W ostatniej rundzie sprzątania gotowej budowli już nie wolno naruszać.
                    p -> config.fixWrong && plan.inRegion(p) && (phase != Phase.CLEANUP || rounds < MAX_ROUNDS));
        }
        return grid;
    }

    /** Stale przegląda budowlę po kawałku: liczy postęp i wyłapuje bloki cofnięte przez serwer lub zniszczone. */
    private void scan() {
        long limit = System.nanoTime() + (scanned ? 1_000_000L : 6_000_000L);
        int w = plan.maxX - plan.minX + 1, l = plan.maxZ - plan.minZ + 1, h = plan.maxY - plan.minY + 1;
        int size = w * l * h;
        if (scanIndex == 0 && !scanned) total = 0;
        for (int n = 0; scanIndex < size; scanIndex++, n++) {
            if ((n & 63) == 63 && System.nanoTime() > limit) return;
            int x = plan.minX + scanIndex % w, z = plan.minZ + scanIndex / w % l, y = plan.minY + scanIndex / (w * l);
            if (plan.kind(x, y, z) != Kind.PRIMARY) continue;
            if (!scanned) total++;
            BlockPos p = plan.world(x, y, z);
            if (!loaded(p)) continue; // zostaje ostatnia znana wartość
            int i = plan.index(x, y, z);
            boolean ok = status(p, plan.state(x, y, z)) == Status.DONE;
            if (ok) scaffolds.remove(p.asLong());
            if (ok != done.get(i)) {
                done.set(i, ok);
                if (!ok && scanned && phase != Phase.CLEAR && (y < layer || phase == Phase.CLEANUP) && !abandoned.containsKey(p.asLong())) {
                    deferred.add(p.asLong());
                }
                if (!ok && scanned && confirmed.remove(p.asLong()) && !dug.contains(p.asLong())) {
                    tries.merge(p.asLong(), 3, Integer::sum);
                    if (++rollbacks >= 12) {
                        pause("Serwer cofa stawiane bloki - sprawdź, czy możesz tu budować");
                        return;
                    }
                }
            }
        }
        scanIndex = 0;
        scanned = true;
    }

    private boolean loaded(BlockPos p) {
        return mc.world.getChunkManager().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4);
    }

    private Status status(BlockPos p, BlockState wanted) {
        return BlockRules.status(mc.world.getBlockState(p), wanted, !mc.world.getBlockState(p.up()).isAir());
    }

    // ---------------------------------------------------------------- wybór pracy

    private void loadLayer() {
        current.clear();
        for (int z = plan.minZ; z <= plan.maxZ; z++) for (int x = plan.minX; x <= plan.maxX; x++) {
            BlockPos p = plan.world(x, layer, z);
            if (phase == Phase.CLEAR) {
                if (plan.kind(x, layer, z) == Kind.AIR && !mc.world.getBlockState(p).isAir()) current.add(p.asLong());
            } else if (plan.kind(x, layer, z) == Kind.PRIMARY && !done.get(plan.index(x, layer, z)) && !abandoned.containsKey(p.asLong())) {
                current.add(p.asLong());
            }
        }
    }

    private void abandon(BlockPos p, String why) {
        long k = p.asLong();
        current.remove(k);
        deferred.remove(k);
        abandoned.put(k, why + ": " + p.toShortString());
    }

    private void postpone(BlockPos p) {
        current.remove(p.asLong());
        if (!abandoned.containsKey(p.asLong())) deferred.add(p.asLong());
    }

    private record Choice(BlockPos pos, double cost) {}

    private Task nearby() {
        if (phase != Phase.BUILD || !supports.isEmpty()) return null;
        Vec3d me = mc.player.getPos();
        int looked = 0;
        for (long k : current) {
            BlockPos p = BlockPos.fromLong(k);
            if (p.getSquaredDistance(me) > 25 || !Aim.hasNeighbour(mc.world, p)) continue;
            BlockState want = plan.wanted(p);
            if (want == null || BlockRules.attached(want) || status(p, want) != Status.EMPTY || !backpack.has(BlockRules.item(want))) continue;
            if (want.getBlock() instanceof FallingBlock && !Aim.clickable(mc.world, p.down())) continue;
            Task t = new Task(p, Action.PLACE, want, BlockRules.item(want), false);
            if (!blocksBody(t) && click(t, me) != null) return t;
            if (++looked > 12) return null;
        }
        return null;
    }

    private void select() {
        body.stop(!Aim.hover);
        if (phase == Phase.CLEANUP) {
            selectCleanup();
            return;
        }
        if (!supports.isEmpty()) {
            selectSupport();
            return;
        }
        if (current.isEmpty()) {
            advance();
            return;
        }
        Vec3d me = mc.player.getPos();
        PriorityQueue<Choice> nearest = new PriorityQueue<>((a, b) -> Double.compare(b.cost, a.cost));
        for (long k : current) {
            BlockPos p = BlockPos.fromLong(k);
            double cost = p.getSquaredDistance(me);
            BlockState want = plan.wanted(p);
            if (want != null && BlockRules.attached(want)) cost += 1e7; // ozdoby po ścianach
            if (nearest.size() < 24) nearest.add(new Choice(p, cost));
            else if (cost < nearest.peek().cost) {
                nearest.poll();
                nearest.add(new Choice(p, cost));
            }
        }
        List<Choice> order = new ArrayList<>(nearest);
        order.sort(Comparator.comparingDouble(Choice::cost));

        Set<Item> lacking = new LinkedHashSet<>();
        List<Task> tasks = new ArrayList<>();
        boolean removed = false;
        for (Choice c : order) {
            if (!loaded(c.pos)) { // daleko - najpierw trzeba tam dojść
                if (tasks.isEmpty()) approach(c.pos);
                if (step == Step.PATH) return;
                continue;
            }
            Task t = plan(c.pos);
            if (t == null) {
                removed = true;
                continue;
            }
            if (t.item != null && !backpack.has(t.item)) {
                lacking.add(t.item);
                continue;
            }
            tasks.add(t);
        }
        // Najpierw to, co da się zrobić bez ruszania się z miejsca.
        for (Task t : tasks) {
            if (!blocksBody(t) && click(t, mc.player.getPos()) != null) {
                fromHere = Aim.hover;
                task = t;
                step = Step.ACT;
                return;
            }
        }
        for (Task t : tasks) {
            if (seek(t)) return;
            postpone(t.pos);
            return; // najwyżej jedno pełne szukanie miejsca na tick
        }
        if (removed || lacking.isEmpty()) return;
        // Przejrzane najbliższe bloki czekają na materiał - sprawdź, czy w warstwie jest coś innego.
        for (long k : current) {
            BlockState want = plan.wanted(BlockPos.fromLong(k));
            Item item = want == null ? null : BlockRules.item(want);
            if (item != null && !backpack.has(item)) lacking.add(item);
        }
        List<Long> possible = new ArrayList<>();
        for (long k : current) {
            BlockState want = plan.wanted(BlockPos.fromLong(k));
            if (want != null && backpack.has(BlockRules.item(want))) possible.add(k);
        }
        if (!possible.isEmpty()) {
            // Przesuń dostępne na bok kolejki: braki odkładamy, resztę budujemy.
            for (Choice c : order) postpone(c.pos);
            return;
        }
        materials(lacking);
    }

    /** Określa, co zrobić z komórką; null, gdy nic (i zdejmuje ją z listy). */
    private Task plan(BlockPos p) {
        long k = p.asLong();
        BlockState now = mc.world.getBlockState(p);
        if (phase == Phase.CLEAR) {
            if (now.isAir() || !now.getFluidState().isEmpty() && now.isReplaceable() || now.getHardness(mc.world, p) < 0
                    || tries.getOrDefault(k, 0) >= MAX_TRIES) {
                current.remove(k);
                return null;
            }
            return new Task(p, Action.BREAK, null, null, false);
        }
        BlockState want = plan.wanted(p);
        Status s = want == null ? Status.DONE : status(p, want);
        if (s == Status.DONE) {
            current.remove(k);
            if (want != null) done.set(plan.index(p));
            scaffolds.remove(k);
            return null;
        }
        int tried = tries.getOrDefault(k, 0);
        if (tried >= (s == Status.STACK || s == Status.ADJUST ? 30 : MAX_TRIES)) {
            abandon(p, "Nie udało się poprawnie postawić " + BlockRules.id(want.getBlock()));
            return null;
        }
        switch (s) {
            case STACK: return new Task(p, Action.STACK, want, BlockRules.item(want), false);
            case ADJUST: return new Task(p, Action.USE, want, null, false);
            case WRONG:
                boolean mine = scaffolds.contains(k) || now.isReplaceable();
                if (!mine && !config.fixWrong) {
                    abandon(p, "Stoi tu inny blok (" + BlockRules.id(now.getBlock()) + "), a niszczenie jest wyłączone");
                    return null;
                }
                if (now.getHardness(mc.world, p) < 0) {
                    abandon(p, "Miejsce zajmuje niezniszczalny blok " + BlockRules.id(now.getBlock()));
                    return null;
                }
                return new Task(p, Action.BREAK, want, null, false);
            default:
                boolean falls = want.getBlock() instanceof FallingBlock && !Aim.clickable(mc.world, p.down());
                if (falls || !Aim.hasNeighbour(mc.world, p)) {
                    postpone(p);
                    return null;
                }
                return new Task(p, Action.PLACE, want, BlockRules.item(want), false);
        }
    }

    private void advance() {
        if (phase == Phase.CLEAR) {
            if (--layer < plan.minY) {
                phase = Phase.BUILD;
                layer = plan.minY;
                tries.clear();
            }
            loadLayer();
            return;
        }
        if (!deferred.isEmpty() && changes > changesAtRetry) {
            // Coś się zmieniło, więc odłożone bloki mogły zyskać oparcie.
            changesAtRetry = changes;
            current.addAll(deferred);
            deferred.clear();
            return;
        }
        if (layer < plan.maxY) {
            layer++;
            loadLayer();
            return;
        }
        if (deferred.isEmpty()) {
            phase = Phase.CLEANUP;
            tries.clear();
            cleanupBudget = 0;
            gridTick = -1;
            return;
        }
        support();
    }

    /** Nic więcej nie ma oparcia: dobuduj tymczasowy łańcuch bloków do najbliższego wiszącego miejsca. */
    private void support() {
        BlockPos best = null;
        for (long k : deferred) {
            BlockPos p = BlockPos.fromLong(k);
            if (best == null || p.getY() < best.getY()
                    || p.getY() == best.getY() && p.getSquaredDistance(mc.player.getPos()) < best.getSquaredDistance(mc.player.getPos())) best = p;
        }
        BlockState want = plan.wanted(best);
        if (want == null) {
            deferred.remove(best.asLong());
            return;
        }
        Item item = BlockRules.item(want);
        if (!backpack.has(item)) {
            current.addAll(deferred);
            deferred.clear();
            materials(new LinkedHashSet<>(Set.of(item)));
            return;
        }
        boolean falls = want.getBlock() instanceof FallingBlock;
        BlockPos from = falls ? best.down() : best;
        if (falls ? Aim.clickable(mc.world, from) : Aim.hasNeighbour(mc.world, best)) {
            // Oparcie jest, ale kliknięcie w nie daje zły kierunek (np. kłoda na boku): podstaw blok z innej strony.
            from = null;
            Direction[] sides = sidesFor(want);
            int n;
            while (from == null && (n = supportTries.merge(best.asLong(), 1, Integer::sum) - 1) < sides.length) {
                BlockPos side = best.offset(sides[n]);
                if (grid().canScaffold(side.getX(), side.getY(), side.getZ())) from = side;
            }
            if (from == null) {
                if (openUp(best)) return;
                abandon(best, "Nie ma skąd postawić " + BlockRules.id(want.getBlock()));
                return;
            }
            falls = true; // trzeba wypełnić samo miejsce podpory, a nie tylko drogę do niego
        }
        long target = best.asLong();
        if (backpack.scaffold() == null) {
            if (config.scaffolding) materials(new LinkedHashSet<>(Set.of(Items.DIRT)));
            else abandon(best, "Blok wisi w powietrzu, a rusztowania są wyłączone");
            if (config.scaffolding) current.add(best.asLong());
            return;
        }
        List<int[]> chain = SupportFinder.chain(new SupportFinder.Cells() {
            @Override public boolean solid(int x, int y, int z) { return Aim.clickable(mc.world, new BlockPos(x, y, z)); }
            @Override public boolean free(int x, int y, int z) {
                BlockPos p = new BlockPos(x, y, z);
                return p.asLong() != target && loaded(p) && y >= mc.world.getBottomY() && grid().canScaffold(x, y, z);
            }
        }, from.getX(), from.getY(), from.getZ(), 48);
        if (chain == null) {
            abandon(best, "Nie da się podeprzeć " + BlockRules.id(want.getBlock()));
            return;
        }
        for (int[] c : chain) supports.add(new BlockPos(c[0], c[1], c[2]));
        if (falls) supports.add(from);
        supportFor = best.asLong();
    }

    /** Miejsce zamknięte z każdej strony: zdejmij na chwilę odsłoniętego sąsiada, zostanie potem odtworzony. */
    private boolean openUp(BlockPos p) {
        if (!config.fixWrong || !opened.add(p.asLong())) return false;
        for (Direction d : Direction.values()) {
            BlockPos n = p.offset(d);
            if (plan.wanted(n) == null || mc.world.getBlockState(n).hasBlockEntity()) continue;
            for (Direction e : Direction.values()) {
                if (Aim.clickable(mc.world, n.offset(e))) continue;
                if (n.offset(e).equals(p)) continue;
                if (seek(new Task(n, Action.BREAK, null, null, false))) return true;
                break;
            }
        }
        return false;
    }

    /** Strony, z których podpora ma największą szansę dać właściwy kierunek. */
    private static Direction[] sidesFor(BlockState want) {
        List<Direction> out = new ArrayList<>(List.of(Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP));
        for (Property<?> p : want.getProperties()) {
            String v = String.valueOf(want.get(p)).toLowerCase(Locale.ROOT);
            if (p.getName().equals("axis")) out.sort(Comparator.comparing(d -> !d.getAxis().toString().equals(v)));
            else if (v.equals("top")) out.sort(Comparator.comparing(d -> d == Direction.DOWN));
        }
        return out.toArray(new Direction[0]);
    }

    private void selectSupport() {
        BlockPos p = supports.peek();
        if (Aim.clickable(mc.world, p)) {
            supports.poll();
            if (supports.isEmpty()) changes++;
            return;
        }
        Item item = backpack.scaffold();
        if (item == null) {
            materials(new LinkedHashSet<>(Set.of(Items.DIRT)));
            return;
        }
        Task t = new Task(p, Action.PLACE, Block.getBlockFromItem(item).getDefaultState(), item, true);
        if (tries.getOrDefault(p.asLong(), 0) >= MAX_TRIES || !seek(t)) {
            supports.clear();
            tries.remove(p.asLong());
            if (supportTries.merge(supportFor, 1, Integer::sum) > 7) {
                abandon(BlockPos.fromLong(supportFor), "Nie udało się podeprzeć bloku");
            }
        }
    }

    private void selectCleanup() {
        // Najpierw załataj dziury, przez które bot przed chwilą przeszedł.
        for (Iterator<Long> it = dug.iterator(); it.hasNext(); ) {
            BlockPos p = BlockPos.fromLong(it.next());
            BlockState want = plan.wanted(p);
            if (want == null || status(p, want) == Status.DONE) {
                it.remove();
                continue;
            }
            Task t = new Task(p, Action.PLACE, want, BlockRules.item(want), false);
            if (status(p, want) == Status.EMPTY && backpack.has(t.item) && tries.getOrDefault(p.asLong(), 0) < MAX_TRIES
                    && !blocksBody(t) && click(t, mc.player.getPos()) != null) {
                task = t;
                step = Step.ACT;
                return;
            }
        }
        // Od ostatnio postawionego: w tej kolejności bot nie odcina sobie drogi powrotnej.
        BlockPos next = null;
        for (long k : scaffolds) next = BlockPos.fromLong(k);
        if (next == null) {
            finish();
            return;
        }
        long key = next.asLong();
        BlockState now = mc.world.getBlockState(next);
        if (loaded(next) && (now.isAir() || now.isReplaceable())) {
            scaffolds.remove(key);
            return;
        }
        Task t = new Task(next, Action.BREAK, null, null, true);
        int tried = tries.getOrDefault(key, 0);
        if (tried >= 4) {
            scaffolds.remove(key);
            problem("Został blok rusztowania: " + next.toShortString());
        } else if (!seek(t)) {
            tries.merge(key, 1, Integer::sum);
            retryLater(key);
        }
    }

    /** Trudno dostępny blok rusztowania trafia na koniec kolejki, a bot dostaje mały zapas na dojście. */
    private void retryLater(long key) {
        List<Long> rest = new ArrayList<>(scaffolds);
        rest.remove(key);
        scaffolds.clear();
        scaffolds.add(key);
        scaffolds.addAll(rest);
        if (tries.getOrDefault(key, 0) == 2) cleanupBudget = Math.max(cleanupBudget, 24);
    }

    private void finish() {
        if (!abandoned.isEmpty() && !secondChance) {
            // Budowla już stoi, więc trudne bloki mają teraz oparcie, którego wcześniej brakowało.
            secondChance = true;
            abandoned.clear();
            tries.clear();
            walkUntil = Aim.hover ? ticks + 1200 : 0;
            supportTries.clear();
            badStands.clear();
        }
        boolean redo = !deferred.isEmpty();
        for (int i = plan.minY; i <= plan.maxY && !redo; i++) {
            int y = i;
            for (int z = plan.minZ; z <= plan.maxZ && !redo; z++) for (int x = plan.minX; x <= plan.maxX && !redo; x++) {
                redo = plan.kind(x, y, z) == Kind.PRIMARY && !done.get(plan.index(x, y, z)) && !abandoned.containsKey(plan.world(x, y, z).asLong());
            }
        }
        if (redo && rounds++ < MAX_ROUNDS) { // np. ściana przebita, żeby wyjść z zamkniętego pokoju
            deferred.clear();
            phase = Phase.BUILD;
            layer = plan.minY;
            loadLayer();
            return;
        }
        letGo();
        state = State.FINISHED;
        int left = total - doneCount();
        message = left == 0 ? "Budowa ukończona!" : "Koniec. Niepostawionych bloków: " + left + " (zobacz Problemy)";
        save();
        say(message);
        SystemToast.add(mc.getToastManager(), SystemToast.Type.PERIODIC_NOTIFICATION, Text.literal("SchematicBuilder AI"), Text.literal(message));
        mc.player.playSound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
    }

    private void materials(Set<Item> lacking) {
        if (config.useShulkers && !backpack.creative()) {
            Map<Item, Integer> need = plan.materials(done);
            Map<Item, Integer> have = backpack.contents(false);
            need.replaceAll((i, n) -> n - have.getOrDefault(i, 0));
            if (lacking.contains(Items.DIRT)) need.merge(Items.DIRT, 64, Integer::sum);
            shulkers = ShulkerRun.start(body, hands, backpack, lacking, need, grid(), plan::occupies);
            if (shulkers != null) {
                message = "Biorę materiały z shulkera";
                return;
            }
        }
        missing.clear();
        missing.addAll(lacking);
        waitTicks = 0;
        state = State.WAITING;
        message = "Brakuje materiałów - uzupełnij ekwipunek";
        say(message + ": " + String.join(", ", lacking.stream().map(i -> i.getName().getString()).toList()));
        mc.player.playSound(SoundEvents.BLOCK_NOTE_BLOCK_PLING.value(), 1, 0.7f);
        save();
    }

    // ---------------------------------------------------------------- dojście

    private Aim.Click click(Task t, Vec3d feet) {
        return switch (t.action) {
            case PLACE, STACK -> Aim.place(mc.world, t.pos, t.wanted, new ItemStack(t.item), feet, hands.reach(), t.action == Action.STACK);
            case USE -> Aim.touch(mc.world, t.pos, feet, hands.reach(), false);
            case BREAK -> dropUnder(t.pos, feet) ? null : Aim.touch(mc.world, t.pos, feet, hands.reach(), true);
        };
    }

    /** Czy zniszczenie bloku zrzuciłoby postać z wysokości: to jedyna podłoga, a pod nią długo pusto. */
    private boolean dropUnder(BlockPos p, Vec3d feet) {
        if (Aim.hover) return false;
        boolean standing = false;
        for (double dx = -0.25; dx <= 0.25; dx += 0.5) for (double dz = -0.25; dz <= 0.25; dz += 0.5) {
            BlockPos under = BlockPos.ofFloored(feet.x + dx, feet.y - 0.3, feet.z + dz);
            if (under.equals(p)) standing = true;
            else if (Aim.clickable(mc.world, under)) return false;
        }
        if (!standing) return false;
        for (int k = 1; k <= 3; k++) if (Aim.clickable(mc.world, p.down(k))) return false;
        return true;
    }

    private boolean blocksBody(Task t) {
        return (t.action == Action.PLACE || t.action == Action.STACK)
                && !t.wanted.getCollisionShape(mc.world, t.pos).isEmpty()
                && mc.player.getBoundingBox().intersects(new Box(t.pos));
    }

    /** Szuka miejsc, z których da się wykonać zadanie, i zaczyna liczyć do nich trasę. */
    private boolean seek(Task t) {
        WorldGrid g = grid();
        Vec3d me = mc.player.getPos();
        boolean solid = (t.action == Action.PLACE || t.action == Action.STACK) && !t.wanted.getCollisionShape(mc.world, t.pos).isEmpty();
        List<Choice> stands = new ArrayList<>();
        for (int dy = -5; dy <= 4; dy++) for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) {
            if (solid && dx == 0 && dz == 0 && dy <= 0 && dy >= -2) continue; // stałby w stawianym bloku
            BlockPos s = t.pos.add(dx, dy, dz);
            if (Aim.hover) {
                if (!PathFinder.flyable(g, s.getX(), s.getY(), s.getZ())) continue;
                // Najlepiej wisieć 2-3 kratki nad warstwą: stamtąd widać najwięcej miejsc naraz.
                double off = Math.abs(dy - 2) * 1.2 + (Math.abs(dx) + Math.abs(dz) < 2 && dy < 1 ? 3 : 0);
                stands.add(new Choice(s, Math.sqrt(s.getSquaredDistance(me)) * 0.4 + off + (roofed(s) ? 3 : 0)
                        + (g.cell(s.getX(), s.getY() + 2, s.getZ()) == Grid.OPEN ? 0 : 5)));
                continue;
            }
            if (!PathFinder.fits(g, s.getX(), s.getY(), s.getZ())) continue;
            byte cell = g.cell(s.getX(), s.getY(), s.getZ());
            if (cell == Grid.CLIMB || cell == Grid.DOOR) continue; // z drabiny i z progu nie da się pewnie celować
            boolean floor = PathFinder.standable(g, s.getX(), s.getY(), s.getZ());
            if (!floor && (!g.scaffolding() || dx == 0 && dz == 0 && dy == 1)) continue;
            double cost = Math.sqrt(s.getSquaredDistance(me)) + (floor ? 0 : 14) + (dy > 0 ? 0 : 1) + (dy < -2 ? 2 : 0) + (roofed(s) ? 3 : 0);
            stands.add(new Choice(s, cost));
        }
        stands.sort(Comparator.comparingDouble(Choice::cost));
        Set<Long> bad = badStands.getOrDefault(t.pos.asLong(), Set.of());
        Set<Long> goals = new HashSet<>();
        long limit = System.nanoTime() + 12_000_000L;
        for (Choice c : stands) {
            BlockPos s = c.pos;
            if (bad.contains(PathFinder.key(s.getX(), s.getY(), s.getZ()))) continue;
            double y = Aim.hover ? s.getY() + 0.2 : g.feetY(s.getX(), s.getY(), s.getZ());
            Vec3d feet = new Vec3d(s.getX() + 0.5, y, s.getZ() + 0.5);
            if (click(t, feet) != null) goals.add(PathFinder.key(s.getX(), s.getY(), s.getZ()));
            if (goals.size() >= (Aim.hover ? 2 : 14) || !goals.isEmpty() && System.nanoTime() > limit) break;
        }
        if (goals.isEmpty()) {
            badStands.remove(t.pos.asLong()); // gdy otoczenie się zmieni, każde miejsce dostanie nową szansę
            return false;
        }
        task = t;
        fromHere = false;
        begin(goals, t.pos);
        return true;
    }

    /** Czy schemat przykryje to miejsce dachem - lepiej wtedy stać na zewnątrz, żeby się nie zamurować. */
    private boolean roofed(BlockPos s) {
        for (int k = 2; k <= 8; k++) if (plan.wanted(s.add(0, k, 0)) != null) return true;
        return false;
    }

    private void begin(Set<Long> goals, BlockPos near) {
        BlockPos from = walker.foot();
        WorldGrid g = grid();
        g.reserved = task != null && task.action == Action.PLACE ? task.pos : null;
        search = new PathFinder(g, from.getX(), from.getY(), from.getZ(), goals, near.getX(), near.getY(), near.getZ(), Aim.hover ? 12_000 : 40_000, 3, Aim.hover);
        step = Step.PATH;
    }

    private void approach(BlockPos p) {
        task = null;
        begin(Set.of(PathFinder.key(p.getX(), p.getY(), p.getZ())), p);
    }

    private void path() {
        body.stop(!Aim.hover);
        long limit = System.nanoTime() + 4_000_000L;
        PathFinder.Status s;
        do s = search.advance(80); while (s == PathFinder.Status.RUNNING && System.nanoTime() < limit);
        if (s == PathFinder.Status.RUNNING) return;
        if (s == PathFinder.Status.FAILED || s == PathFinder.Status.PARTIAL && phase == Phase.CLEANUP) {
            failed(true);
            return;
        }
        walker.follow(search.path());
        if (s == PathFinder.Status.PARTIAL) task = null; // po dojściu wybierzemy cel od nowa
        search = null;
        step = Step.MOVE;
    }

    private void move() {
        Hands.Result r = walker.tick();
        if (r == Hands.Result.BUSY) return;
        hands.reset();
        if (r == Hands.Result.OK && task != null) step = Step.ACT;
        else if (r == Hands.Result.OK) step = Step.SELECT;
        else failed(false);
    }

    private void failed(boolean noRoute) {
        search = null;
        step = Step.SELECT;
        Task t = task;
        task = null;
        if (t == null) {
            if (noRoute) pause("Nie mogę dojść do budowy - podejdź bliżej i wznów");
            return;
        }
        int n = tries.merge(t.pos.asLong(), 1, Integer::sum);
        if (Aim.hover && n >= 2) walkUntil = ticks + 500;
        if (t.scaffold && phase == Phase.CLEANUP) retryLater(t.pos.asLong());
        if (t.scaffold) return; // pętle rusztowań same pilnują liczby prób
        if (phase == Phase.CLEAR) {
            if (noRoute) current.remove(t.pos.asLong());
        } else if (n >= MAX_TRIES) abandon(t.pos, noRoute ? "Nie ma dojścia" : "Nie udało się dojść");
        else postpone(t.pos);
    }

    // ---------------------------------------------------------------- praca

    private void act() {
        if (Aim.hover && !fromHere && task.action == Action.PLACE && !body.slow() && click(task, mc.player.getPos()) == null) {
            // Postać jeszcze sunie do celu, więc po drodze stawia to, co akurat ma w zasięgu.
            Task near = nearby();
            if (near != null) {
                hands.reset();
                task = near;
                fromHere = true;
            }
        }
        Task t = task;
        Hands.Result r = switch (t.action) {
            case PLACE, STACK -> fromHere && click(t, mc.player.getPos()) == null && !hands.canClick(t.pos, t.wanted, t.item, t.action == Action.STACK)
                    ? Hands.Result.FAIL : hands.place(t.pos, t.wanted, t.item, t.action == Action.STACK);
            case USE -> hands.use(t.pos);
            case BREAK -> dropUnder(t.pos, mc.player.getPos()) ? Hands.Result.FAIL : hands.breakBlock(t.pos);
        };
        if (r == Hands.Result.BUSY) return;
        if (r == Hands.Result.FAIL) hands.reset();
        if (r == Hands.Result.FAIL && fromHere && ++passing % 5 != 0) {
            step = Step.SELECT;
            task = null;
            return;
        }
        if (r == Hands.Result.OK) passing = 0;
        long k = t.pos.asLong();
        step = Step.SELECT;
        task = null;
        if (r == Hands.Result.FAIL || t.action == Action.STACK || t.action == Action.USE) tries.merge(k, 1, Integer::sum);
        if (r == Hands.Result.FAIL) {
            BlockPos at = walker.foot();
            badStands.computeIfAbsent(k, i -> new HashSet<>()).add(PathFinder.key(at.getX(), at.getY(), at.getZ()));
            if (!t.scaffold && phase == Phase.BUILD) postpone(t.pos);
            return;
        }
        changes++;
        badStands.remove(k);
        if (t.scaffold) {
            if (t.action == Action.PLACE) scaffolds.add(k);
            else scaffolds.remove(k);
            return;
        }
        if (t.action == Action.BREAK) {
            scaffolds.remove(k);
            if (t.wanted == null && plan.wanted(t.pos) != null) dugThrough(t.pos);
            return;
        }
        if (t.action == Action.USE) return;
        placed++;
        pace.addLast(System.currentTimeMillis());
        if (pace.size() > 60) pace.removeFirst();
        if (status(t.pos, t.wanted) == Status.DONE) {
            done.set(plan.index(t.pos));
            current.remove(k);
            dug.remove(k);
            confirmed.add(k);
        } else if (t.action == Action.PLACE && status(t.pos, t.wanted) == Status.WRONG) tries.merge(k, 1, Integer::sum);
    }
}
