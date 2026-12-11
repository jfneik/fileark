package com.fileark.web;

import com.fileark.core.exception.ErrorCode;
import com.fileark.core.exception.FileArkException;
import com.fileark.core.execute.FsFileOps;
import com.fileark.core.execute.PreflightChecker;
import com.fileark.core.execute.TransactionalExecutor;
import com.fileark.core.model.Category;
import com.fileark.core.model.FileMeta;
import com.fileark.core.plan.PlanStatus;
import com.fileark.core.plan.Planner;
import com.fileark.core.port.DuplicateStore;
import com.fileark.core.rule.ActionType;
import com.fileark.core.rule.Condition;
import com.fileark.core.rule.FieldType;
import com.fileark.core.rule.Operator;
import com.fileark.core.rule.Rule;
import com.fileark.core.rule.RuleAction;
import com.fileark.core.rule.RuleEngine;
import com.fileark.storage.Database;
import com.fileark.storage.SchemaMigrator;
import com.fileark.storage.SqliteDuplicateStore;
import com.fileark.storage.SqliteFileRepository;
import com.fileark.storage.SqlitePlanStore;
import com.fileark.storage.SqliteQuarantineStore;
import com.fileark.storage.SqliteRuleStore;
import com.fileark.storage.SqliteScanStore;
import com.fileark.storage.SqliteSettingsStore;
import com.fileark.storage.SqliteUndoLogStore;
import com.fileark.web.api.CreatePlanRequest;
import com.fileark.web.api.FileController;
import com.fileark.web.api.GlobalExceptionHandler;
import com.fileark.web.api.RuleController;
import com.fileark.web.service.PlanService;
import com.fileark.web.service.WatchManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileArkWebRegressionTest {

    @TempDir
    Path dir;

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-19T00:00:00Z"), ZoneId.of("UTC"));

    Database db;
    SqliteScanStore scanStore;
    SqliteFileRepository fileRepo;
    SqliteDuplicateStore dupStore;
    SqliteRuleStore ruleStore;
    SqlitePlanStore planStore;
    SqliteUndoLogStore undoStore;
    SqliteQuarantineStore quarantineStore;
    SqliteSettingsStore settingsStore;

    @BeforeEach
    void setUp() {
        db = new Database(dir.resolve("web.db"));
        new SchemaMigrator(db).migrate();
        scanStore = new SqliteScanStore(db);
        fileRepo = new SqliteFileRepository(db);
        dupStore = new SqliteDuplicateStore(db);
        ruleStore = new SqliteRuleStore(db);
        planStore = new SqlitePlanStore(db);
        undoStore = new SqliteUndoLogStore(db);
        quarantineStore = new SqliteQuarantineStore(db);
        settingsStore = new SqliteSettingsStore(db);
    }

    @Test
    void thumbnailScalesLargeImageProportionallyAndKeepsSmallImageSize() throws Exception {
        Path bigImg = dir.resolve("big.png");
        writePng(bigImg, 1000, 500);
        Path smallImg = dir.resolve("small.png");
        writePng(smallImg, 100, 50);

        long scanId = scanStore.create(dir.toString());
        List<FileMeta> saved = fileRepo.insertAll(scanId, List.of(
                new FileMeta(0, bigImg, Files.size(bigImg), Instant.EPOCH, "image/png", Category.IMAGE),
                new FileMeta(0, smallImg, Files.size(smallImg), Instant.EPOCH, "image/png", Category.IMAGE)));

        FileController controller = new FileController(fileRepo);
        var bigResp = controller.thumbnail(saved.get(0).id());
        assertThat(bigResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        BufferedImage bigThumb = ImageIO.read(new ByteArrayInputStream(bigResp.getBody()));
        assertThat(bigThumb.getWidth()).isEqualTo(240);
        assertThat(bigThumb.getHeight()).isEqualTo(120);

        var smallResp = controller.thumbnail(saved.get(1).id());
        assertThat(smallResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        BufferedImage smallThumb = ImageIO.read(new ByteArrayInputStream(smallResp.getBody()));
        assertThat(smallThumb.getWidth()).isEqualTo(100);
        assertThat(smallThumb.getHeight()).isEqualTo(50);

        assertThat(controller.thumbnail(999_999L).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void ruleControllerValidatesRegexTraversalAndExistence() {
        RuleController controller = new RuleController(ruleStore);
        Rule badRegex = new Rule(0, "坏正则", 1, true,
                List.of(new Condition(FieldType.NAME_REGEX_FIELD, Operator.MATCHES, "[bad")),
                new RuleAction(ActionType.MOVE, "docs", null));
        assertThatThrownBy(() -> controller.create(badRegex))
                .isInstanceOf(FileArkException.class)
                .extracting(e -> ((FileArkException) e).code())
                .isEqualTo(ErrorCode.INVALID_REQUEST);

        Rule badTraversal = new Rule(0, "越界", 1, true,
                List.of(new Condition(FieldType.TYPE, Operator.EQ, "IMAGE")),
                new RuleAction(ActionType.MOVE, "../escape", null));
        assertThatThrownBy(() -> controller.create(badTraversal))
                .isInstanceOf(FileArkException.class)
                .extracting(e -> ((FileArkException) e).code())
                .isEqualTo(ErrorCode.INVALID_PATH);

        Rule valid = new Rule(0, "正常规则", 1, true,
                List.of(new Condition(FieldType.TYPE, Operator.EQ, "IMAGE")),
                new RuleAction(ActionType.MOVE, "{type}", null));
        assertThatThrownBy(() -> controller.update(404L, valid))
                .isInstanceOf(FileArkException.class);
    }

    @Test
    void planServiceRejectsSuspectedDuplicateGroup() {
        long scanId = scanStore.create(dir.toString());
        List<FileMeta> saved = fileRepo.insertAll(scanId, List.of(
                new FileMeta(0, dir.resolve("a.txt"), 10, Instant.EPOCH, "text/plain", Category.DOCUMENT),
                new FileMeta(0, dir.resolve("b.txt"), 10, Instant.EPOCH, "text/plain", Category.DOCUMENT)));
        long groupId = dupStore.createGroup(scanId, "s10:x", DuplicateStore.GroupStatus.SUSPECTED,
                List.of(saved.get(0).id(), saved.get(1).id()));

        PlanService service = new PlanService(new Planner(new RuleEngine(CLOCK), CLOCK),
                dupStore, ruleStore, scanStore, fileRepo);
        assertThatThrownBy(() -> service.buildDraft(
                new CreatePlanRequest("DUPLICATE_CLEANUP", groupId, "NEWEST", null)))
                .isInstanceOf(FileArkException.class);
    }

    @Test
    void watchManagerUsesWatchRootAndAvoidsRecursiveMoveOrEmptyTagPlan() throws Exception {
        Path watchRoot = Files.createDirectories(dir.resolve("watch"));
        ruleStore.create(new Rule(0, "图片归类", 1, true,
                List.of(new Condition(FieldType.TYPE, Operator.EQ, "IMAGE")),
                new RuleAction(ActionType.MOVE, "{type}", null)));
        ruleStore.create(new Rule(0, "文档标签", 2, true,
                List.of(new Condition(FieldType.TYPE, Operator.EQ, "DOCUMENT")),
                new RuleAction(ActionType.TAG, null, "doc")));

        RuleEngine engine = new RuleEngine(CLOCK);
        Planner planner = new Planner(engine, CLOCK);
        FsFileOps fs = new FsFileOps();
        TransactionalExecutor executor = new TransactionalExecutor(planStore, undoStore, quarantineStore,
                fs, new PreflightChecker(fs), dir.resolve("quarantine"), CLOCK, 30);
        WatchManager manager = new WatchManager(ruleStore, engine, planner, planStore, executor, settingsStore);

        Path img = watchRoot.resolve("pic.png");
        writePng(img, 16, 16);
        Path doc = Files.writeString(watchRoot.resolve("note.txt"), "hello");

        var handle = WatchManager.class.getDeclaredMethod("handleNewFile", Path.class, Path.class);
        handle.setAccessible(true);
        handle.invoke(manager, watchRoot, img);
        Path moved = watchRoot.resolve("image").resolve("pic.png");
        assertThat(Files.exists(moved)).isTrue();
        assertThat(planStore.listPlans()).hasSize(1);
        assertThat(planStore.listPlans().getFirst().status()).isEqualTo(PlanStatus.EXECUTED);

        // 再次收到已移动文件的事件，目标路径相同，不应嵌套 image/image/pic.png
        handle.invoke(manager, watchRoot, moved);
        assertThat(Files.exists(moved)).isTrue();
        assertThat(Files.exists(watchRoot.resolve("image/image/pic.png"))).isFalse();
        assertThat(planStore.listPlans()).hasSize(1);

        // TAG 规则无文件操作，不应创建空计划
        handle.invoke(manager, watchRoot, doc);
        assertThat(planStore.listPlans()).hasSize(1);
    }

    @Test
    void globalExceptionHandlerAvoidsNullStringDetail() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        var resp = handler.fileArk(new FileArkException(ErrorCode.INVALID_REQUEST, "参数缺失"));
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(resp.getBody()).containsEntry("code", "INVALID_REQUEST")
                .containsEntry("message", "参数缺失")
                .containsEntry("detail", "");
    }

    private static void writePng(Path path, int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, w, h);
        g.dispose();
        ImageIO.write(img, "png", path.toFile());
    }
}
