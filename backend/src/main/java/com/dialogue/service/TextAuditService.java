package com.dialogue.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dialogue.entity.DialogueChapter;
import com.dialogue.entity.DialogueNode;
import com.dialogue.entity.GameGlossary;
import com.dialogue.entity.GameItem;
import com.dialogue.entity.SensitiveWord;
import com.dialogue.mapper.DialogueChapterMapper;
import com.dialogue.mapper.DialogueNodeMapper;
import com.dialogue.mapper.GameGlossaryMapper;
import com.dialogue.mapper.GameItemMapper;
import com.dialogue.mapper.SensitiveWordMapper;
import com.dialogue.vo.TextAuditVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 台词字数统计、敏感词扫描与世界观术语一致性检测服务
 */
@Service
@RequiredArgsConstructor
public class TextAuditService {

    private final DialogueChapterMapper chapterMapper;
    private final DialogueNodeMapper nodeMapper;
    private final SensitiveWordMapper sensitiveWordMapper;
    private final GameGlossaryMapper glossaryMapper;
    private final GameItemMapper itemMapper;

    public TextAuditVO auditChapter(Long chapterId, int charLimit) {
        DialogueChapter chapter = chapterMapper.selectById(chapterId);
        if (chapter == null) {
            throw new IllegalArgumentException("章节不存在: " + chapterId);
        }

        List<DialogueNode> nodes = nodeMapper.selectList(
                new LambdaQueryWrapper<DialogueNode>().eq(DialogueNode::getChapterId, chapterId));
        List<SensitiveWord> sensitiveWords = sensitiveWordMapper.selectList(null);
        List<GameGlossary> glossaries = glossaryMapper.selectList(
                new LambdaQueryWrapper<GameGlossary>().eq(GameGlossary::getProjectId, chapter.getProjectId()));
        List<GameItem> gameItems = itemMapper.listWithoutBlob(chapter.getProjectId());

        TextAuditVO vo = new TextAuditVO();
        vo.setChapterId(chapterId);
        vo.setTotalNodes(nodes.size());
        vo.setCharLimit(charLimit);

        int totalChars = 0;
        int maxChars = 0;

        for (DialogueNode node : nodes) {
            String content = node.getContent() == null ? "" : node.getContent();
            int len = content.codePointCount(0, content.length());
            totalChars += len;
            if (len > maxChars) {
                maxChars = len;
            }
            String speaker = StringUtils.hasText(node.getSpeaker()) ? node.getSpeaker() : "旁白";
            vo.getSpeakerWordCounts().merge(speaker, len, Integer::sum);

            if (len > charLimit) {
                vo.getOverLimitNodes().add(new TextAuditVO.OverLimitItem(
                        node.getId(), node.getNodeKey(), speaker, len));
            }

            // 敏感词检测
            for (SensitiveWord sw : sensitiveWords) {
                if (StringUtils.hasText(sw.getWord()) && content.contains(sw.getWord())) {
                    vo.getSensitiveHits().add(new TextAuditVO.SensitiveHit(
                            node.getId(), node.getNodeKey(), speaker,
                            sw.getWord(), sw.getLevel(), sw.getReplacement(), content));
                }
            }

            // 术语误用/别称检测
            for (GameGlossary g : glossaries) {
                if (StringUtils.hasText(g.getAliases())) {
                    String[] aliases = g.getAliases().split("[,，]");
                    for (String alias : aliases) {
                        String trimmed = alias.trim();
                        if (!trimmed.isEmpty() && content.contains(trimmed)) {
                            vo.getGlossaryWarnings().add(new TextAuditVO.GlossaryWarning(
                                    node.getId(), node.getNodeKey(), trimmed, g.getTerm()));
                        }
                    }
                }
            }

            // 道具曾用名/别称一致性检测（联动道具图鉴库）
            for (GameItem gi : gameItems) {
                if (StringUtils.hasText(gi.getAliases())) {
                    String[] aliases = gi.getAliases().split("[,，]");
                    for (String alias : aliases) {
                        String trimmed = alias.trim();
                        if (!trimmed.isEmpty() && !trimmed.equals(gi.getName()) && content.contains(trimmed)) {
                            vo.getGlossaryWarnings().add(new TextAuditVO.GlossaryWarning(
                                    node.getId(), node.getNodeKey(), trimmed, gi.getName() + "（标准道具定名）"));
                        }
                    }
                }
            }
        }

        vo.setTotalChars(totalChars);
        vo.setMaxSingleNodeChars(maxChars);
        vo.setOverLimitCount(vo.getOverLimitNodes().size());
        return vo;
    }
}
