package com.fileark.web.api;

import com.fileark.core.exception.ErrorCode;
import com.fileark.core.exception.FileArkException;
import com.fileark.core.port.RuleStore;
import com.fileark.core.rule.ActionType;
import com.fileark.core.rule.Condition;
import com.fileark.core.rule.FieldType;
import com.fileark.core.rule.Operator;
import com.fileark.core.rule.Rule;
import com.fileark.core.rule.RuleAction;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

@RestController
@RequestMapping("/api/rules")
public class RuleController {

    private final RuleStore ruleStore;

    public RuleController(RuleStore ruleStore) {
        this.ruleStore = ruleStore;
    }

    @GetMapping
    public List<Rule> list() {
        return ruleStore.all();
    }

    @PostMapping
    public Rule create(@RequestBody Rule rule) {
        validate(rule);
        long id = ruleStore.create(rule);
        return new Rule(id, rule.name().trim(), rule.priority(), rule.enabled(),
                rule.conditions(), rule.action());
    }

    @PutMapping("/{id}")
    public Rule update(@PathVariable long id, @RequestBody Rule rule) {
        validate(rule);
        boolean exists = ruleStore.all().stream().anyMatch(r -> r.id() == id);
        if (!exists) {
            throw new FileArkException(ErrorCode.INVALID_REQUEST, "规则不存在: " + id);
        }
        Rule updated = new Rule(id, rule.name().trim(), rule.priority(), rule.enabled(),
                rule.conditions(), rule.action());
        ruleStore.update(updated);
        return updated;
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable long id) {
        ruleStore.delete(id);
    }

    private static void validate(Rule rule) {
        if (rule == null) {
            throw new FileArkException(ErrorCode.INVALID_REQUEST, "规则不能为空");
        }
        if (rule.name() == null || rule.name().isBlank()) {
            throw new FileArkException(ErrorCode.INVALID_REQUEST, "规则名称不能为空");
        }
        if (rule.conditions() == null || rule.conditions().isEmpty()) {
            throw new FileArkException(ErrorCode.INVALID_REQUEST, "至少需要一条规则条件");
        }
        for (Condition c : rule.conditions()) {
            if (c == null || c.field() == null || c.op() == null || c.value() == null || c.value().isBlank()) {
                throw new FileArkException(ErrorCode.INVALID_REQUEST, "规则条件字段、运算符与值不能为空");
            }
            if (c.op() == Operator.MATCHES) {
                try {
                    Pattern.compile(c.value());
                } catch (PatternSyntaxException e) {
                    throw new FileArkException(ErrorCode.INVALID_REQUEST, "非法正则表达式: " + c.value(), e.getMessage(), e);
                }
            }
            if (c.field() == FieldType.SIZE_BYTES || c.field() == FieldType.AGE_DAYS) {
                try {
                    Double.parseDouble(c.value());
                } catch (NumberFormatException e) {
                    throw new FileArkException(ErrorCode.INVALID_REQUEST, "数值条件格式非法: " + c.value());
                }
            }
        }
        RuleAction action = rule.action();
        if (action == null || action.type() == null) {
            throw new FileArkException(ErrorCode.INVALID_REQUEST, "规则动作不能为空");
        }
        if (action.type() == ActionType.MOVE || action.type() == ActionType.RENAME) {
            String tpl = action.targetTemplate();
            if (tpl == null || tpl.isBlank()) {
                throw new FileArkException(ErrorCode.INVALID_REQUEST, "目标模板不能为空");
            }
            if (tpl.contains("..")) {
                throw new FileArkException(ErrorCode.INVALID_PATH, "模板不允许包含上级路径引用: " + tpl);
            }
            if (action.type() == ActionType.RENAME && (tpl.contains("/") || tpl.contains("\\"))) {
                throw new FileArkException(ErrorCode.INVALID_PATH, "重命名模板不允许包含路径分隔符: " + tpl);
            }
            if (action.type() == ActionType.MOVE) {
                String sample = tpl.replace("{type}", "other").replace("{yyyy}", "2026")
                        .replace("{MM}", "01").replace("{dd}", "01")
                        .replace("{name}", "sample").replace("{ext}", ".txt");
                try {
                    if (Path.of(sample).isAbsolute()) {
                        throw new FileArkException(ErrorCode.INVALID_PATH, "移动模板必须为相对路径: " + tpl);
                    }
                } catch (InvalidPathException e) {
                    throw new FileArkException(ErrorCode.INVALID_PATH, "移动模板非法: " + tpl, e.getMessage(), e);
                }
            }
        }
    }
}
