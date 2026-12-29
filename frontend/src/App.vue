<template>
  <CharacterNetwork v-if="networkId" :key="networkId" :project-id="networkId"
    :project-name="projects.find(p => p.id === networkId)?.name" />
  <div v-show="!networkId" class="app-layout">
    <!-- 顶部导航栏 -->
    <header class="top-header">
      <div class="brand">
        <el-icon size="20"><Connection /></el-icon>
        <span>游戏剧情对话管理系统</span>
        <span class="brand-badge">SpringBoot + Vue3 统一图模型</span>
      </div>
      <div class="toolbar-group">
        <a v-if="currentProjectId" class="network-entry" :href="'#/relationships/' + currentProjectId">
          <el-icon><Share /></el-icon>角色关系网
        </a>
        <el-button size="small" type="primary" plain :disabled="!currentProjectId" @click="openAssetDialog('items')">
          <el-icon><Collection /></el-icon>&nbsp;道具图鉴库 ({{ gameItems.length }})
        </el-button>
        <el-button size="small" type="info" plain :disabled="!currentProjectId" @click="openAssetDialog('characters')">
          <el-icon><Collection /></el-icon>&nbsp;角色与术语库
        </el-button>
        <el-button size="small" type="warning" plain @click="openAuditDialog" :disabled="!currentChapterId">
          <el-icon><DocumentChecked /></el-icon>&nbsp;字数与敏感词检查
        </el-button>
        <el-button size="small" type="success" plain @click="openVersionDrawer" :disabled="!currentChapterId">
          <el-icon><Clock /></el-icon>&nbsp;版本记录与回滚
        </el-button>
      </div>
    </header>

    <div class="main-body">
      <!-- 左侧：项目与章节管理栏 -->
      <aside class="left-sidebar">
        <div class="sidebar-section">
          <div class="sidebar-title">
            <span>游戏项目</span>
            <el-button type="primary" link size="small" @click="projectDialogVisible = true">+ 新建</el-button>
          </div>
          <el-select
            v-model="currentProjectId"
            placeholder="选择项目"
            style="width: 100%"
            @change="onProjectChange"
          >
            <el-option
              v-for="p in projects"
              :key="p.id"
              :label="`${p.name} (${p.genre})`"
              :value="p.id"
            />
          </el-select>
          <div v-if="currentProject" class="project-desc">{{ currentProject.description }}</div>
          <el-button type="danger" size="small" class="delete-project" :icon="Delete"
            :disabled="!currentProject || deletingProject" @click="askDeleteProject">
            删除该项目
          </el-button>
        </div>

        <div class="sidebar-section" style="border-bottom: none; padding-bottom: 4px">
          <div class="sidebar-title">
            <span>剧情章节 ({{ chapters.length }})</span>
            <div style="display: flex; gap: 6px; align-items: center">
              <el-button type="success" link size="small" @click="openImportDialog" :disabled="!currentProjectId">
                导入表
              </el-button>
              <el-button type="primary" link size="small" @click="chapterDialogVisible = true" :disabled="!currentProjectId">
                + 新建
              </el-button>
            </div>
          </div>
        </div>

        <div class="chapter-list">
          <div v-for="group in groupedChapters" :key="group.key" class="category-group">
            <div class="category-header" @click="toggleCategory(group.key)">
              <span class="category-name">
                {{ collapsedCategories.has(group.key) ? '▸' : '▾' }} {{ group.name }} ({{ group.items.length }})
              </span>
              <span v-if="group.source" class="category-actions" @click.stop>
                <el-button type="primary" link size="small" @click="openSourceConfig(group.source)">配置</el-button>
                <el-button type="success" link size="small" @click="reimportSource(group.source)">重导</el-button>
              </span>
            </div>
            <template v-if="!collapsedCategories.has(group.key)">
              <div
                v-for="ch in group.items"
                :key="ch.id"
                class="chapter-item"
                :class="{ active: ch.id === currentChapterId }"
                @click="selectChapter(ch.id)"
              >
                <div class="chapter-code">
                  {{ ch.chapterCode }} · v{{ ch.versionNo || 1 }}
                  <el-tag
                    v-if="bindingByChapterId.get(ch.id)"
                    size="small"
                    :type="writebackTagType(bindingByChapterId.get(ch.id).lastWritebackStatus)"
                    style="margin-left: 4px; height: 18px; line-height: 16px; padding: 0 5px"
                  >
                    {{ writebackTagLabel(bindingByChapterId.get(ch.id).lastWritebackStatus) }}
                  </el-tag>
                </div>
                <div class="chapter-title">{{ ch.title }}</div>
                <div class="chapter-meta">
                  <span>{{ ch.summary ? ch.summary.slice(0, 22) + '…' : '暂无梗概' }}</span>
                </div>
              </div>
            </template>
          </div>
        </div>
      </aside>

      <!-- 中间：工具栏 + 流程图画布 -->
      <main class="workspace-area">
        <div class="toolbar">
          <div class="toolbar-group">
            <el-button type="primary" size="small" @click="createNewNode" :disabled="!currentChapterId">
              <el-icon><Plus /></el-icon>&nbsp;新增对话节点
            </el-button>
            <el-button size="small" :loading="arranging" @click="autoLayout" :disabled="!nodes.length">
              <el-icon><Grid /></el-icon>&nbsp;自动排版
            </el-button>
            <el-divider direction="vertical" />
            <span v-if="currentChapter" style="font-size: 13px; color: #475569; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; max-width: 280px">
              当前章节：<b>{{ currentChapter.title }}</b>（{{ nodes.length }}/{{ edges.length }}）
            </span>
          </div>

          <div class="toolbar-group">
            <template v-if="currentBinding && currentSource">
              <el-button size="small" type="info" plain @click="openChapterMetaDialog">
                表头 / 引用码
              </el-button>
              <span style="display: inline-flex; align-items: center; gap: 4px; font-size: 12px; color: #475569">
                自动写回
                <el-switch
                  :model-value="currentSource.autoWriteback === 1"
                  size="small"
                  @change="toggleAutoWriteback"
                />
              </span>
              <el-tag
                size="small"
                :type="writebackTagType(currentBinding.lastWritebackStatus)"
                :title="currentBinding.lastWritebackMessage || ''"
              >
                {{ writebackTagLabel(currentBinding.lastWritebackStatus) }}
              </el-tag>
              <el-button size="small" type="success" plain :loading="writingBack" @click="manualWriteBack">
                {{ demoSync ? '模拟写回' : '立即写回' }}
              </el-button>
              <el-divider direction="vertical" />
            </template>
            <el-button type="danger" size="small" plain @click="runIntegrityCheck" :disabled="!currentChapterId">
              <el-icon><CircleCheck /></el-icon>&nbsp;完整性检查
            </el-button>
            <el-button type="primary" size="small" plain @click="openExportDialog('json')" :disabled="!currentChapterId">
              <el-icon><Download /></el-icon>&nbsp;导出程序格式
            </el-button>
          </div>
        </div>

        <!-- 触发上下文栏：直接展示当前章节的触发地点、时机、条件等元数据 -->
        <div
          v-if="currentBinding && currentSource"
          style="display: flex; align-items: center; gap: 8px; padding: 6px 14px; background: #f8fafc; border-bottom: 1px solid #e2e8f0; flex-wrap: wrap; font-size: 12px"
        >
          <span style="color: #64748b; font-weight: 600; flex-shrink: 0">触发上下文：</span>
          <el-tag
            v-for="chip in currentContextChips"
            :key="chip.key"
            size="small"
            :type="chip.priority ? 'primary' : 'info'"
            effect="plain"
            :title="chip.tooltip"
            style="cursor: pointer"
            @click="openChapterMetaDialog"
          >
            {{ chip.label }}：{{ chip.value }}
          </el-tag>
          <span v-if="!currentContextChips.length" style="color: #94a3b8">
            暂无触发地点 / 时机字段，点击右侧可添加
          </span>
          <el-button
            size="small"
            type="primary"
            link
            style="margin-left: auto"
            @click="openChapterMetaDialog"
          >
            编辑触发条件 / 表头
          </el-button>
        </div>

        <FlowCanvas ref="canvas"
          :nodes="nodes"
          :edges="edges"
          :characters="characters"
          :selected-node-id="selectedNodeId"
          :error-node-ids="errorNodeIds"
          :warning-node-ids="warningNodeIds"
          :cycle-node-keys="cycleNodeKeys"
          @select-node="selectedNodeId = $event"
          @move-node="onMoveNode"
          @create-edge="onCreateEdge"
        />
      </main>

      <!-- 右侧：节点与分支连线属性面板 -->
      <InspectorPanel
        :node="selectedNode"
        :all-nodes="nodes"
        :outgoing-edges="selectedNodeOutgoingEdges"
        :characters="characters"
        :items="gameItems"
        @save-node="onSaveNode"
        @delete-node="onDeleteNode"
        @add-edge="onCreateEdge"
        @update-edge="onUpdateEdge"
        @delete-edge="onDeleteEdge"
      />
    </div>

    <el-dialog v-model="deleteVisible" title="删除项目" width="min(420px, 92vw)"
      :close-on-click-modal="false" :close-on-press-escape="!deletingProject" :show-close="!deletingProject"
      @closed="deleteTarget = null">
      <p class="delete-question">是否确定删除此项目？该动作无法撤回。</p>
      <p class="delete-target">{{ deleteTarget?.name }}（{{ deleteTarget?.code }}）</p>
      <p class="delete-detail">该项目的章节、台词、连线、历史版本、角色及图片、道具图鉴、关系网和术语都将一并删除。</p>
      <template #footer>
        <el-button :disabled="deletingProject" @click="deleteVisible = false">取消</el-button>
        <el-button type="danger" :loading="deletingProject" @click="confirmDeleteProject">确认删除</el-button>
      </template>
    </el-dialog>

    <!-- 新建项目弹窗 -->
    <el-dialog v-model="projectDialogVisible" title="新建游戏项目" width="440px">
      <el-form :model="projectForm" label-width="80px" size="small">
        <el-form-item label="项目名称"><el-input v-model="projectForm.name" /></el-form-item>
        <el-form-item label="项目代号"><el-input v-model="projectForm.code" placeholder="如 STAR_RELIC" /></el-form-item>
        <el-form-item label="游戏类型">
          <el-select v-model="projectForm.genre" style="width: 100%">
            <el-option label="RPG" value="RPG" />
            <el-option label="AVG" value="AVG" />
            <el-option label="SLG" value="SLG" />
            <el-option label="ACT" value="ACT" />
          </el-select>
        </el-form-item>
        <el-form-item label="简介说明"><el-input v-model="projectForm.description" type="textarea" :rows="3" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button size="small" @click="projectDialogVisible = false">取消</el-button>
        <el-button size="small" type="primary" @click="submitProject">确定</el-button>
      </template>
    </el-dialog>

    <!-- 新建章节弹窗 -->
    <el-dialog v-model="chapterDialogVisible" title="新建剧情章节" width="440px">
      <el-form :model="chapterForm" label-width="80px" size="small">
        <el-form-item label="章节编号"><el-input v-model="chapterForm.chapterCode" placeholder="如 CH03" /></el-form-item>
        <el-form-item label="章节标题"><el-input v-model="chapterForm.title" placeholder="如 第三章：星核觉醒" /></el-form-item>
        <el-form-item label="剧情梗概"><el-input v-model="chapterForm.summary" type="textarea" :rows="3" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button size="small" @click="chapterDialogVisible = false">取消</el-button>
        <el-button size="small" type="primary" @click="submitChapter">确定</el-button>
      </template>
    </el-dialog>

    <!-- 完整性检查结果抽屉 -->
    <el-drawer v-model="integrityDrawerVisible" title="剧情结构完整性检查报告" size="480px">
      <div v-if="integrityReport">
        <el-alert
          :title="integrityReport.passed ? '结构检查通过：未发现断链、死节点或有向循环！' : `检测到 ${integrityReport.errorCount} 处严重错误，${integrityReport.warningCount} 处警告`"
          :type="integrityReport.passed ? 'success' : 'error'"
          show-icon
          :closable="false"
          style="margin-bottom: 14px"
        />

        <div class="stat-grid">
          <div class="stat-box"><div class="stat-val">{{ integrityReport.totalNodes }}</div><div class="stat-lbl">总节点数</div></div>
          <div class="stat-box"><div class="stat-val">{{ integrityReport.totalEdges }}</div><div class="stat-lbl">总连线数</div></div>
          <div class="stat-box error"><div class="stat-val">{{ integrityReport.errorCount }}</div><div class="stat-lbl">严重错误</div></div>
          <div class="stat-box warn"><div class="stat-val">{{ integrityReport.warningCount }}</div><div class="stat-lbl">孤立警告</div></div>
        </div>

        <div v-if="integrityReport.entryIssue" class="issue-card error">{{ integrityReport.entryIssue }}</div>
        <el-divider content-position="left">1. 无效跳转目标 ({{ integrityReport.brokenTargets.length }})</el-divider>
        <div v-if="!integrityReport.brokenTargets.length" class="pass-line">全部跳转目标有效</div>
        <div v-for="(item, idx) in integrityReport.brokenTargets" :key="'b'+idx" class="issue-card error" @click="focusNode(item.nodeId)">
          <b>[{{ item.nodeKey }}] {{ item.speaker }}</b>：{{ item.message }}
        </div>

        <el-divider content-position="left">2. 无出口死节点 ({{ integrityReport.deadEndNodes.length }})</el-divider>
        <div v-if="!integrityReport.deadEndNodes.length" class="pass-line">未发现非结束死节点</div>
        <div v-for="(item, idx) in integrityReport.deadEndNodes" :key="'d'+idx" class="issue-card error" @click="focusNode(item.nodeId)">
          <b>[{{ item.nodeKey }}] {{ item.speaker }}</b>：{{ item.message }}
        </div>

        <el-divider content-position="left">3. 有向环路检测 ({{ integrityReport.cycles.length }})</el-divider>
        <div v-if="!integrityReport.cycles.length" class="pass-line">未检测到有向环路</div>
        <div v-for="(c, idx) in integrityReport.cycles" :key="'c'+idx" class="issue-card error" @click="focusNode(nodes.find(n => n.nodeKey === c.pathKeys[0])?.id)">
          <b>环路 #{{ idx + 1 }}</b>：{{ c.description }}
        </div>

        <el-divider content-position="left">4. 不可达孤立节点 ({{ integrityReport.orphanNodes.length }})</el-divider>
        <div v-if="!integrityReport.orphanNodes.length" class="pass-line">所有节点均从起始节点可达</div>
        <div v-for="(item, idx) in integrityReport.orphanNodes" :key="'o'+idx" class="issue-card warn" @click="focusNode(item.nodeId)">
          <b>[{{ item.nodeKey }}] {{ item.speaker }}</b>：{{ item.message }}
        </div>
      </div>
    </el-drawer>

    <!-- 多格式导出弹窗 -->
    <el-dialog v-model="exportDialogVisible" title="导出程序可读剧情数据" width="760px">
      <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px">
        <el-radio-group v-model="exportFormat" size="small" @change="openExportDialog">
          <el-radio-button label="json">JSON (Unity / Web / 通用)</el-radio-button>
          <el-radio-button label="csv">CSV (配置表 / 本地化翻译)</el-radio-button>
          <el-radio-button label="lua">Lua Table (手游热更新脚本)</el-radio-button>
        </el-radio-group>
        <el-button type="primary" size="small" @click="downloadExportFile">下载 {{ exportFilename }}</el-button>
      </div>
      <div class="code-preview">{{ exportContent }}</div>
    </el-dialog>

    <!-- 台词字数与敏感词审核弹窗 -->
    <el-dialog v-model="auditDialogVisible" title="台词字数统计、敏感词与术语一致性检查" width="760px">
      <div v-if="auditReport">
        <div class="stat-grid">
          <div class="stat-box"><div class="stat-val">{{ auditReport.totalChars }}</div><div class="stat-lbl">章节总字数</div></div>
          <div class="stat-box"><div class="stat-val">{{ auditReport.maxSingleNodeChars }}</div><div class="stat-lbl">单句最长字数</div></div>
          <div class="stat-box error"><div class="stat-val">{{ auditReport.sensitiveHits.length }}</div><div class="stat-lbl">敏感词命中</div></div>
          <div class="stat-box warn"><div class="stat-val">{{ auditReport.glossaryWarnings.length }}</div><div class="stat-lbl">术语不规范</div></div>
        </div>

        <el-divider content-position="left">角色台词字数分布</el-divider>
        <div style="display: flex; gap: 8px; flex-wrap: wrap">
          <el-tag v-for="(cnt, spk) in auditReport.speakerWordCounts" :key="spk" size="large" effect="plain">
            {{ spk }}：<b>{{ cnt }}</b> 字
          </el-tag>
        </div>

        <el-divider content-position="left">超长台词（超过 {{ auditReport.charLimit }} 字）</el-divider>
        <div v-if="!auditReport.overLimitNodes.length" class="pass-line">无超长台词</div>
        <div v-for="item in auditReport.overLimitNodes" :key="item.nodeId">
          <el-button link type="warning" @click="focusNode(item.nodeId)">
            {{ item.nodeKey }} · {{ item.speaker }} · {{ item.charCount }} 字，点击定位
          </el-button>
        </div>

        <el-divider content-position="left">敏感词检测结果 ({{ auditReport.sensitiveHits.length }})</el-divider>
        <el-table v-if="auditReport.sensitiveHits.length" :data="auditReport.sensitiveHits" size="small" border>
          <el-table-column prop="nodeKey" label="节点" width="90" />
          <el-table-column prop="speaker" label="说话人" width="90" />
          <el-table-column prop="word" label="命中词" width="100" />
          <el-table-column prop="replacement" label="建议替换" width="100" />
          <el-table-column prop="snippet" label="台词上下文" />
        </el-table>
        <div v-else class="pass-line">未检测到敏感词</div>

        <el-divider content-position="left">世界观术语一致性提示 ({{ auditReport.glossaryWarnings.length }})</el-divider>
        <el-table v-if="auditReport.glossaryWarnings.length" :data="auditReport.glossaryWarnings" size="small" border>
          <el-table-column prop="nodeKey" label="节点" width="100" />
          <el-table-column prop="usedAlias" label="检测到非标准别称" width="160" />
          <el-table-column prop="standardTerm" label="建议统一为标准术语" />
        </el-table>
        <div v-else class="pass-line">术语使用规范一致</div>
      </div>
    </el-dialog>

    <!-- 版本历史与回滚抽屉 -->
    <el-drawer v-model="versionDrawerVisible" title="章节版本快照与回滚" size="460px">
      <div style="background: #f8fafc; padding: 12px; border-radius: 8px; margin-bottom: 14px">
        <div style="font-size: 13px; font-weight: 600; margin-bottom: 8px">保存当前章节为新版本快照</div>
        <el-input v-model="versionForm.versionTag" size="small" placeholder="版本标签（如 v2.0-评审定稿）" style="margin-bottom: 6px" />
        <el-input v-model="versionForm.commitMessage" size="small" placeholder="本次修改说明" style="margin-bottom: 8px" />
        <el-button type="primary" size="small" style="width: 100%" @click="saveSnapshot">提交版本快照</el-button>
      </div>

      <el-timeline>
        <el-timeline-item
          v-for="v in versions"
          :key="v.id"
          :timestamp="v.createdAt"
          placement="top"
          type="primary"
        >
          <el-card shadow="never" body-style="padding: 10px 12px">
            <div style="display: flex; justify-content: space-between; align-items: center">
              <b>v{{ v.versionNo }} · {{ v.versionTag }}</b>
              <el-button type="warning" size="small" plain @click="rollbackTo(v.id)">回滚到此版本</el-button>
            </div>
            <div style="font-size: 12.5px; color: #475569; margin-top: 4px">{{ v.commitMessage }}</div>
            <div style="font-size: 11.5px; color: #94a3b8; margin-top: 4px">
              {{ v.nodeCount }} 节点 / {{ v.edgeCount }} 连线 · 提交人：{{ v.createdBy }}
            </div>
          </el-card>
        </el-timeline-item>
      </el-timeline>
    </el-drawer>

    <!-- 角色/道具/术语/敏感词管理弹窗 -->
    <AssetManagerDialog
      v-model="assetDialogVisible"
      :initial-tab="assetInitialTab"
      :project-id="currentProjectId"
      :project-name="currentProject?.name"
      :nodes="nodes"
      @updated="loadWorldAssets"
      @locate-node="locateChapterNode"
    />

    <!-- 导入外部 JSON/CSV 数据源弹窗 -->
    <el-dialog v-model="importDialogVisible" title="导入外部游戏 JSON / CSV（自动分类 + 双向同步）" width="520px">
      <p v-if="demoSync">演示模式只使用内存示例，不读取或修改本机文件。</p>
      <p v-else>新绑定默认自动写回原文件。首次写回保留 .bak 备份，可在分类配置中关闭自动写回。</p>
      <el-form :model="importForm" label-width="100px" size="small">
        <el-form-item :label="demoSync ? '示例文件名' : '本机路径'">
          <el-input v-model="importForm.path" placeholder="输入本机文件夹路径，或单个 .json / .csv 文件路径" />
          <div v-if="!demoSync" style="margin-top: 6px; display: flex; gap: 6px; flex-wrap: wrap">
            <el-button size="small" plain @click="openFsBrowser">
              浏览本机文件夹 / 文件
            </el-button>
          </div>
        </el-form-item>
        <el-form-item v-if="!demoSync" label="目录全选">
          <el-switch v-model="importForm.includeAll" />
          <span>开启后导入当前目录全部 JSON / CSV；关闭时仅导入自动识别的标准剧情文件。</span>
        </el-form-item>
        <el-form-item label="自定义分类名">
          <el-input v-model="importForm.categoryName" placeholder="留空则按文件名自动命名（导入目录时每个文件一个分类）" />
        </el-form-item>
        <el-form-item label="数据格式">
          <el-select v-model="importForm.presetType" style="width: 100%">
            <el-option label="自动识别（JSON / CSV 推荐）" value="auto" />
            <el-option label="CSV 表格对话 (csv_table)" value="csv_table" />
            <el-option label="通用 JSON 结构 (generic)" value="generic" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="importDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="importingJson" @click="submitImportJson">导入并生成分类</el-button>
      </template>
    </el-dialog>

    <!-- 网页内置本机目录 / 文件浏览弹窗（零命令行、跨平台） -->
    <el-dialog v-model="fsDialogVisible" title="浏览本机文件夹或 JSON / CSV 文件" width="620px" append-to-body>
      <div style="display: flex; gap: 6px; align-items: center; flex-wrap: wrap; margin-bottom: 10px">
        <el-button size="small" plain :disabled="fsState.parentPath === null || fsState.loading" @click="loadFsDirectory(fsState.parentPath)">
          返回上一级
        </el-button>
        <el-button
          v-for="root in fsState.roots"
          :key="root"
          size="small"
          :type="fsState.currentPath.startsWith(root) ? 'primary' : ''"
          plain
          @click="loadFsDirectory(root)"
        >
          {{ root }}
        </el-button>
      </div>
      <div style="display: flex; gap: 6px; margin-bottom: 10px">
        <el-input
          v-model="fsState.addressInput"
          size="small"
          placeholder="当前目录（可输入路径后按回车跳转）"
          @keyup.enter="loadFsDirectory(fsState.addressInput)"
        />
        <el-button size="small" @click="loadFsDirectory(fsState.addressInput)">跳转</el-button>
      </div>
      <div
        style="height: 300px; overflow-y: auto; border: 1px solid #dcdfe6; border-radius: 6px; padding: 4px"
      >
        <div
          v-if="fsState.loading"
          style="padding: 40px 16px; text-align: center; color: #909399; font-size: 13px"
        >
          正在读取目录...
        </div>
        <div
          v-else-if="!fsState.entries.length"
          style="padding: 40px 16px; text-align: center; color: #909399; font-size: 13px"
        >
          该目录下暂无子文件夹或 .json / .csv 文件
        </div>
        <div
          v-else
          v-for="item in fsState.entries"
          :key="item.path"
          @click="fsState.selectedPath = item.path"
          @dblclick="onFsEntryDblClick(item)"
          :style="{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            padding: '6px 10px',
            borderRadius: '4px',
            cursor: 'pointer',
            fontSize: '13px',
            backgroundColor: fsState.selectedPath === item.path ? '#ecf5ff' : 'transparent',
            color: fsState.selectedPath === item.path ? '#409eff' : '#303133'
          }"
        >
          <span style="overflow: hidden; text-overflow: ellipsis; white-space: nowrap">
            {{ item.isDirectory ? '📁' : '📄' }} {{ item.name }}
          </span>
          <span style="display: flex; align-items: center; gap: 8px; flex-shrink: 0; color: #909399; font-size: 12px">
            <span v-if="!item.isDirectory">{{ formatFsSize(item.size) }}</span>
            <el-button
              v-if="item.isDirectory"
              size="small"
              link
              type="primary"
              @click.stop="loadFsDirectory(item.path)"
            >
              进入
            </el-button>
          </span>
        </div>
      </div>
      <div style="margin-top: 10px; font-size: 12px; color: #606266; word-break: break-all">
        当前将选定：<strong>{{ fsState.selectedPath || fsState.currentPath || '（请先进入目录或点选条目）' }}</strong>
      </div>
      <template #footer>
        <el-button @click="fsDialogVisible = false">取消</el-button>
        <el-button
          v-if="fsState.currentPath"
          plain
          @click="confirmFsSelection(fsState.currentPath)"
        >
          选定当前目录
        </el-button>
        <el-button
          type="primary"
          :disabled="!fsState.selectedPath && !fsState.currentPath"
          @click="confirmFsSelection(fsState.selectedPath || fsState.currentPath)"
        >
          确认选择
        </el-button>
      </template>
    </el-dialog>

    <!-- 分类重命名 & 表头字段映射配置弹窗 -->
    <el-dialog v-model="sourceDialogVisible" title="分类名称与表头字段映射配置" width="540px">
      <el-form :model="sourceForm" label-width="100px" size="small">
        <el-form-item label="分类名称">
          <el-input v-model="sourceForm.categoryName" placeholder="自定义左侧显示的分类名称" />
        </el-form-item>
        <el-form-item label="绑定文件">
          <el-input :model-value="sourceForm.filePath" disabled />
        </el-form-item>
        <el-form-item label="自动写回原文件">
          <el-switch v-model="sourceForm.autoWriteback" />
          <span v-if="!demoSync" style="margin-left: 8px; font-size: 12px; color: #64748b">
            首次写回自动留 .bak 备份；存在断链/缺入口时不覆写原文件
          </span>
        </el-form-item>
        <el-form-item label="表头映射 JSON">
          <el-input v-model="sourceForm.fieldMappingJson" type="textarea" :rows="7" style="font-family: monospace" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button type="danger" plain style="float: left" @click="removeSourceBinding">解绑该分类</el-button>
        <el-button @click="sourceDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitSourceConfig">保存配置</el-button>
      </template>
    </el-dialog>

    <!-- 章节引用代码与触发上下文 / 表头弹窗 -->
    <el-dialog v-model="metaDialogVisible" title="章节触发上下文与表头配置" width="640px">
      <el-form :model="metaForm" label-width="100px" size="small">
        <el-form-item label="引用代码 (id)">
          <el-input v-model="metaForm.itemKey" placeholder="如 event_001 / ch01_intro" />
        </el-form-item>
        <el-form-item label="章节标题">
          <el-input v-model="metaForm.title" />
        </el-form-item>
        <el-form-item label="剧情梗概">
          <el-input v-model="metaForm.summary" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="触发与表头">
          <div style="width: 100%">
            <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 8px">
              <el-radio-group :model-value="metaEditorMode" size="small" @update:model-value="switchMetaEditorMode">
                <el-radio-button value="table">可视化字段表</el-radio-button>
                <el-radio-button value="json">JSON 源码</el-radio-button>
              </el-radio-group>
              <el-button v-if="metaEditorMode === 'table'" size="small" type="primary" plain @click="addMetaHeaderRow">
                + 新增字段
              </el-button>
            </div>

            <div
              v-if="metaEditorMode === 'table'"
              style="max-height: 280px; overflow-y: auto; border: 1px solid #e2e8f0; border-radius: 6px; padding: 8px; display: flex; flex-direction: column; gap: 6px"
            >
              <div
                v-if="!metaHeaderRows.length"
                style="text-align: center; color: #94a3b8; padding: 20px 0; font-size: 12px"
              >
                暂无表头字段，点右上角「+ 新增字段」添加地点、时机、触发条件等字段
              </div>
              <div
                v-for="(row, idx) in metaHeaderRows"
                :key="idx"
                style="display: grid; grid-template-columns: 140px 88px 1fr 48px; gap: 6px; align-items: center"
              >
                <el-input v-model="row.key" size="small" placeholder="字段名 如 floor" />
                <el-select v-model="row.type" size="small">
                  <el-option label="文本" value="string" />
                  <el-option label="数字" value="number" />
                  <el-option label="布尔" value="boolean" />
                  <el-option label="JSON" value="json" />
                </el-select>
                <el-select v-if="row.type === 'boolean'" v-model="row.value" size="small">
                  <el-option label="是 (true)" value="true" />
                  <el-option label="否 (false)" value="false" />
                </el-select>
                <el-input v-else v-model="row.value" size="small" placeholder="字段值" />
                <el-button size="small" type="danger" link @click="removeMetaHeaderRow(idx)">删除</el-button>
              </div>
            </div>

            <el-input
              v-else
              v-model="metaForm.customHeadersJson"
              type="textarea"
              :rows="10"
              style="font-family: monospace"
            />
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="metaDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitChapterMeta">保存并同步</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import {
  ElAlert, ElButton, ElCard, ElDialog, ElDivider, ElDrawer, ElForm, ElFormItem, ElIcon, ElInput,
  ElOption, ElRadioButton, ElRadioGroup, ElSelect, ElSwitch, ElTable, ElTableColumn, ElTag,
  ElTimeline, ElTimelineItem, ElMessage, ElMessageBox
} from './ui.js'
import { Delete, Share, CircleCheck, Clock, Collection, Connection, DocumentChecked, Download, Grid, Plus } from '@element-plus/icons-vue'
import { layoutGraph, nextNodeKey } from './domain/graph.js'
import { parseHeadersObject, extractContextChips, objectToHeaderRows, headerRowsToObject } from './domain/contextHeaders.js'
import { ref, reactive, computed, onMounted, onUnmounted, defineAsyncComponent, nextTick } from 'vue'
import { createWritebackQueue } from './domain/writeback.js'
import { projectApi, chapterApi, graphApi, assetApi, externalApi } from './api/dialogueApi'
import FlowCanvas from './components/FlowCanvas.vue'
import InspectorPanel from './components/InspectorPanel.vue'
import AssetManagerDialog from './components/AssetManagerDialog.vue'

const CharacterNetwork = defineAsyncComponent(() => import('./components/CharacterNetwork.vue'))
const routeProject = () => Number(location.hash.match(/^#\/relationships\/(\d+)$/)?.[1]) || null
const networkId = ref(routeProject())
function syncPage() {
  networkId.value = routeProject()
  if (!networkId.value) loadCharacters()
}
onMounted(() => window.addEventListener('hashchange', syncPage))
onUnmounted(() => window.removeEventListener('hashchange', syncPage))

const projects = ref([])
const currentProjectId = ref(null)
const chapters = ref([])
const currentChapterId = ref(null)
const nodes = ref([])
const edges = ref([])
const characters = ref([])
const gameItems = ref([])
const selectedNodeId = ref(null)

// Dialogs & Drawers
const projectDialogVisible = ref(false)
const deleteVisible = ref(false)
const deleteTarget = ref(null)
const deletingProject = ref(false)
const chapterDialogVisible = ref(false)
const assetDialogVisible = ref(false)
const assetInitialTab = ref('characters')
const integrityDrawerVisible = ref(false)
const exportDialogVisible = ref(false)
const auditDialogVisible = ref(false)
const versionDrawerVisible = ref(false)

const projectForm = reactive({ name: '', code: '', genre: 'RPG', description: '' })
const chapterForm = reactive({ chapterCode: '', title: '', summary: '' })
const versionForm = reactive({ versionTag: '', commitMessage: '' })

const integrityReport = ref(null)
const exportFormat = ref('json')
const exportContent = ref('')
const exportFilename = ref('')
const auditReport = ref(null)
const versions = ref([])

// 外部 JSON 数据源与章节绑定状态
const externalSources = ref([])
const externalBindings = ref([])
const collapsedCategories = ref(new Set())
const importDialogVisible = ref(false)
const importingJson = ref(false)
const fsDialogVisible = ref(false)
const fsState = reactive({
  loading: false,
  roots: [],
  currentPath: '',
  parentPath: null,
  addressInput: '',
  selectedPath: '',
  entries: []
})
const importForm = reactive({ includeAll:false, path: '', categoryName: '', presetType: 'auto' })
const sourceDialogVisible = ref(false)
const sourceForm = reactive({ id: null, categoryName: '', filePath: '', autoWriteback: true, fieldMappingJson: '{}' })
const metaDialogVisible = ref(false)
const metaEditorMode = ref('table')
const metaHeaderRows = ref([])
const metaForm = reactive({ chapterId: null, itemKey: '', title: '', summary: '', customHeadersJson: '{}' })
const writingBack = ref(false)
const demoSync = ref(false)

const sourceById = computed(() => new Map(externalSources.value.map((s) => [s.id, s])))
const bindingByChapterId = computed(() => new Map(externalBindings.value.map((b) => [b.chapterId, b])))
const currentBinding = computed(() => bindingByChapterId.value.get(currentChapterId.value) || null)
const currentSource = computed(() => (currentBinding.value ? sourceById.value.get(currentBinding.value.sourceId) || null : null))

const groupedChapters = computed(() => {
  const groups = []
  const bySource = new Map()
  const unbound = []
  for (const ch of chapters.value) {
    const b = bindingByChapterId.value.get(ch.id)
    if (b && sourceById.value.has(b.sourceId)) {
      if (!bySource.has(b.sourceId)) bySource.set(b.sourceId, [])
      bySource.get(b.sourceId).push(ch)
    } else {
      unbound.push(ch)
    }
  }
  for (const src of externalSources.value) {
    groups.push({
      key: `src_${src.id}`,
      name: src.categoryName,
      source: src,
      items: bySource.get(src.id) || []
    })
  }
  if (unbound.length > 0 || groups.length === 0) {
    groups.push({
      key: 'default',
      name: groups.length === 0 ? '全部章节' : '默认章节',
      source: null,
      items: unbound
    })
  }
  return groups
})

const toggleCategory = (key) => {
  const next = new Set(collapsedCategories.value)
  if (next.has(key)) next.delete(key)
  else next.add(key)
  collapsedCategories.value = next
}

const writebackTagType = (status) => {
  if (status === 'SYNCED') return 'success'
  if (status === 'DRAFT') return 'warning'
  if (status === 'ERROR') return 'danger'
  return 'info'
}

const writebackTagLabel = (status) => {
  if (status === 'IMPORTED') return '已导入'
  if (status === 'PENDING') return '待写回'
  if (status === 'SYNCED') return demoSync.value ? '已模拟' : '已写回'
  if (status === 'DRAFT') return '草稿'
  if (status === 'PAUSED') return '手动'
  if (status === 'ERROR') return '失败'
  return '未同步'
}

const loadExternalBindings = async (projectId) => {
  if (!projectId) {
    externalSources.value = []
    externalBindings.value = []
    return
  }
  try {
    const res = await externalApi.listBindings(projectId)
    if (currentProjectId.value !== projectId) return
    externalSources.value = res.sources || []
    externalBindings.value = res.bindings || []
    demoSync.value = !!res.demo
  } catch (err) {
    if (currentProjectId.value !== projectId) return
    ElMessage.error('加载外部文件绑定失败，请重新加载。' + (err.message || ''))
    externalSources.value = []
    externalBindings.value = []
  }
}

const writebacks = createWritebackQueue(async (binding, automatic) => {
  const id = binding.chapterId
  const latest = () => {
    const current = bindingByChapterId.value.get(id)
    return current?.id === binding.id ? current : binding
  }
  const title = chapters.value.find(ch => ch.id === id)?.title || binding.itemKey
  try {
    const res = await externalApi.writeBack(id, automatic)
    if (!res?.bound) return
    Object.assign(latest(), { lastWritebackStatus:res.status, lastWritebackMessage:res.message })
    if (res.status === 'ERROR') ElMessage.error(title + ' · ' + res.message)
    else if (res.status === 'DRAFT') ElMessage.warning(title + ' · ' + res.message)
    else if (!automatic) ElMessage.success(res.message)
  } catch (err) {
    const message = '写回未确认，请检查连接后点击「立即写回」。' + (err.message || '')
    Object.assign(latest(), { lastWritebackStatus:'ERROR', lastWritebackMessage:message })
    ElMessage.error(title + ' · ' + message)
  }
})

function scheduleAutoWriteback(binding) {
  if (!binding) return
  binding.lastWritebackStatus = 'PENDING'
  binding.lastWritebackMessage = '已保存到工作台，等待写回'
  writebacks.schedule(binding)
}

function warnPending(event) {
  if (!writebacks.busy()) return
  event.preventDefault()
  event.returnValue = ''
}
onMounted(() => window.addEventListener('beforeunload', warnPending))
onUnmounted(() => window.removeEventListener('beforeunload', warnPending))

const openImportDialog = () => {
  importForm.includeAll = false
  importForm.path = demoSync.value ? '示例剧情.csv' : ''
  importForm.categoryName = ''
  importForm.presetType = 'auto'
  importDialogVisible.value = true
}

const loadFsDirectory = async (targetPath = '') => {
  fsState.loading = true
  try {
    const data = await externalApi.listFs(targetPath || '')
    fsState.roots = data.roots || []
    fsState.currentPath = data.currentPath || ''
    fsState.parentPath = data.parentPath ?? null
    fsState.addressInput = fsState.currentPath
    fsState.selectedPath = ''
    fsState.entries = data.entries || []
  } catch (err) {
    ElMessage.error(err.message || '无法读取目录')
  } finally {
    fsState.loading = false
  }
}

const openFsBrowser = async () => {
  fsDialogVisible.value = true
  await loadFsDirectory(importForm.path || '')
}

const onFsEntryDblClick = (item) => {
  if (item.isDirectory) {
    loadFsDirectory(item.path)
  } else {
    confirmFsSelection(item.path)
  }
}

const confirmFsSelection = (chosenPath) => {
  if (!chosenPath) return
  importForm.path = chosenPath
  fsDialogVisible.value = false
}

const formatFsSize = (bytes) => {
  if (!bytes || bytes < 1024) return `${bytes || 0} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}

const submitImportJson = async () => {
  if (!importForm.path.trim()) return ElMessage.warning('请填写 JSON / CSV 文件或目录路径')
  importingJson.value = true
  try {
    const res = await externalApi.importJson(currentProjectId.value, { ...importForm })
    importDialogVisible.value = false
    if (res.importedFileCount) {
      const itemHint = res.importedItemCount ? `，同步收录 ${res.importedItemCount} 件游戏道具` : ''
      ElMessage.success(`已导入 ${res.importedFileCount} 个分类，共 ${res.importedChapterCount} 个章节${itemHint}`)
    } else if (res.importedItemCount) {
      ElMessage.success(`已同步收录 ${res.importedItemCount} 件游戏道具`)
    }
    if (res.skippedFiles?.length) ElMessage.warning(`已跳过 ${res.skippedFiles.length} 个已绑定文件。要覆盖草稿，请使用分类旁的「重导」。`)
    if (res.ignoredFiles?.length) ElMessage.warning('本次仅导入预设文件，其他文件可单独导入或开启目录全选。')
    await onProjectChange()
  } catch (err) {
    ElMessage.error(err.message || '导入失败')
  } finally {
    importingJson.value = false
  }
}

const openSourceConfig = (src) => {
  sourceForm.id = src.id
  sourceForm.categoryName = src.categoryName
  sourceForm.filePath = src.filePath
  sourceForm.autoWriteback = src.autoWriteback === 1
  sourceForm.fieldMappingJson = src.fieldMappingJson || '{}'
  sourceDialogVisible.value = true
}

const submitSourceConfig = async () => {
  if (!sourceForm.categoryName.trim()) return ElMessage.warning('分类名称不能为空')
  try {
    const updated = await externalApi.updateSource(sourceForm.id, {
      categoryName: sourceForm.categoryName.trim(),
      autoWriteback: sourceForm.autoWriteback,
      fieldMappingJson: sourceForm.fieldMappingJson
    })
    const idx = externalSources.value.findIndex((s) => s.id === updated.id)
    if (idx >= 0) externalSources.value[idx] = updated
    sourceDialogVisible.value = false
    ElMessage.success('分类与表头映射配置已保存')
  } catch (err) {
    ElMessage.error(err.message || '保存配置失败，请检查 JSON 格式')
  }
}

const removeSourceBinding = async () => {
  if (!await confirmChange('确认解绑该分类吗？原文件和工作台章节都会保留。')) return
  await externalApi.deleteSource(sourceForm.id, false)
  sourceDialogVisible.value = false
  await loadExternalBindings(currentProjectId.value)
  ElMessage.success('已解绑该分类')
}

const reimportSource = async (src) => {
  if (writebacks.busy()) return ElMessage.warning('正在写回，请完成后再重导')
  if (!await confirmChange(`重新从磁盘导入「${src.categoryName}」会覆盖工作台内该分类的当前草稿，确认继续吗？`)) return
  try {
    const res = await externalApi.reimportSource(src.id)
    ElMessage.success(`已重新导入 ${res.importedChapterCount} 个章节`)
    await onProjectChange()
  } catch (err) {
    ElMessage.error(err.message || '重新导入失败')
  }
}

const toggleAutoWriteback = async (val) => {
  if (!currentSource.value) return
  try {
    const updated = await externalApi.updateSource(currentSource.value.id, { autoWriteback: !!val })
    const idx = externalSources.value.findIndex((s) => s.id === updated.id)
    if (idx >= 0) externalSources.value[idx] = updated
    ElMessage.success(val ? '已开启自动写回' : '已关闭自动写回（改为手动同步）')
  } catch (err) {
    ElMessage.error('切换自动写回失败，请刷新核对。' + (err.message || ''))
  }
}

const manualWriteBack = async () => {
  if (!currentBinding.value || writingBack.value) return
  writingBack.value = true
  try {
    await writebacks.run(currentBinding.value)
  } finally {
    writingBack.value = false
  }
}

const openChapterMetaDialog = () => {
  if (!currentChapter.value || !currentBinding.value) return
  metaForm.chapterId = currentChapter.value.id
  metaForm.itemKey = currentBinding.value.itemKey || currentChapter.value.chapterCode
  metaForm.title = currentChapter.value.title || ''
  metaForm.summary = currentChapter.value.summary || ''
  metaForm.customHeadersJson = currentBinding.value.customHeadersJson || '{}'
  metaHeaderRows.value = objectToHeaderRows(parseHeadersObject(metaForm.customHeadersJson))
  metaEditorMode.value = 'table'
  metaDialogVisible.value = true
}

const switchMetaEditorMode = (nextMode) => {
  if (nextMode === metaEditorMode.value) return
  if (nextMode === 'json') {
    try {
      const obj = headerRowsToObject(metaHeaderRows.value)
      metaForm.customHeadersJson = JSON.stringify(obj, null, 2)
      metaEditorMode.value = 'json'
    } catch (err) {
      ElMessage.warning(err.message || '请先修正表格字段')
    }
  } else {
    try {
      const parsed = JSON.parse(metaForm.customHeadersJson || '{}')
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        throw new Error('附加表头必须是 JSON 对象')
      }
      metaHeaderRows.value = objectToHeaderRows(parsed)
      metaEditorMode.value = 'table'
    } catch (err) {
      ElMessage.warning(err.message || 'JSON 格式有误，无法切换为表格视图')
    }
  }
}

const addMetaHeaderRow = () => {
  metaHeaderRows.value.push({ key: '', type: 'string', value: '' })
}

const removeMetaHeaderRow = (idx) => {
  metaHeaderRows.value.splice(idx, 1)
}

const submitChapterMeta = async () => {
  if (!metaForm.itemKey.trim()) return ElMessage.warning('引用代码不能为空')
  try {
    let headersJson = metaForm.customHeadersJson
    if (metaEditorMode.value === 'table') {
      headersJson = JSON.stringify(headerRowsToObject(metaHeaderRows.value), null, 2)
      metaForm.customHeadersJson = headersJson
    }
    const res = await externalApi.updateChapterMeta(metaForm.chapterId, {
      itemKey: metaForm.itemKey.trim(),
      title: metaForm.title.trim(),
      summary: metaForm.summary,
      customHeadersJson: headersJson
    })
    const chIdx = chapters.value.findIndex((c) => c.id === res.chapter.id)
    if (chIdx >= 0) chapters.value[chIdx] = res.chapter
    const bIdx = externalBindings.value.findIndex((b) => b.chapterId === res.chapter.id)
    if (bIdx >= 0) externalBindings.value[bIdx] = res.binding
    metaDialogVisible.value = false
    if (res.writeback && res.writeback.status === 'SYNCED') {
      ElMessage.success('表头与引用代码已保存并同步')
    } else if (res.writeback?.status === 'ERROR') {
      ElMessage.error(res.writeback.message)
    } else if (res.writeback && res.writeback.status === 'DRAFT') {
      ElMessage.warning(res.writeback.message)
    } else {
      ElMessage.success('表头与引用代码已保存')
    }
  } catch (err) {
    ElMessage.error(err.message || '保存失败，请检查 JSON 格式')
  }
}

const currentProject = computed(() => projects.value.find((p) => p.id === currentProjectId.value))
const currentChapter = computed(() => chapters.value.find((c) => c.id === currentChapterId.value))
const currentContextChips = computed(() => extractContextChips(currentBinding.value?.customHeadersJson || '{}'))
const selectedNode = computed(() => nodes.value.find((n) => n.id === selectedNodeId.value) || null)
const selectedNodeOutgoingEdges = computed(() =>
  edges.value.filter((e) => e.sourceNodeId === selectedNodeId.value)
)

const errorNodeIds = computed(() => {
  const s = new Set()
  if (!integrityReport.value) return s
  integrityReport.value.brokenTargets.forEach((x) => s.add(x.nodeId))
  integrityReport.value.deadEndNodes.forEach((x) => s.add(x.nodeId))
  return s
})
const warningNodeIds = computed(() => {
  const s = new Set()
  if (!integrityReport.value) return s
  integrityReport.value.orphanNodes.forEach((x) => s.add(x.nodeId))
  return s
})
const cycleNodeKeys = computed(() => {
  const s = new Set()
  if (!integrityReport.value) return s
  integrityReport.value.cycles.forEach((c) => c.pathKeys.forEach((k) => s.add(k)))
  return s
})

const loadProjects = async () => {
  projects.value = await projectApi.list()
  if (projects.value.length && !currentProjectId.value) {
    currentProjectId.value = projects.value.find(p => p.id === networkId.value)?.id ?? projects.value[0].id
    await onProjectChange()
  }
}

const openAssetDialog = (tab = 'characters') => {
  assetInitialTab.value = tab
  assetDialogVisible.value = true
}

const loadCharacters = async () => {
  if (!currentProjectId.value) return
  const id = currentProjectId.value
  const people = await assetApi.listCharacters(id)
  if (currentProjectId.value === id) characters.value = people
}

const loadGameItems = async () => {
  if (!currentProjectId.value) return
  const id = currentProjectId.value
  try {
    const payload = await assetApi.listItems(id)
    if (currentProjectId.value === id) gameItems.value = payload?.items || []
  } catch {
    if (currentProjectId.value === id) gameItems.value = []
  }
}

const loadWorldAssets = async () => {
  await Promise.all([loadCharacters(), loadGameItems(), currentChapterId.value ? selectChapter(currentChapterId.value) : Promise.resolve()])
}

const locateChapterNode = async ({ chapterId, nodeId }) => {
  if (!chapterId) return
  if (currentChapterId.value !== chapterId) {
    await selectChapter(chapterId)
  }
  if (nodeId) {
    selectedNodeId.value = nodeId
  }
}

const onProjectChange = async () => {
  const project = currentProjectId.value
  versions.value = []
  exportContent.value = ''
  exportFilename.value = ''

  integrityReport.value = null
  auditReport.value = null
  characters.value = []
  gameItems.value = []
  currentChapterId.value = null
  nodes.value = []
  edges.value = []
  chapters.value = []
  selectedNodeId.value = null
  if (!project) return
  const [people, list, itemPayload] = await Promise.all([
    assetApi.listCharacters(project),
    chapterApi.list(project),
    assetApi.listItems(project).catch(() => ({ items: [] })),
    loadExternalBindings(project)
  ])
  if (currentProjectId.value !== project) return
  characters.value = people
  gameItems.value = itemPayload?.items || []
  chapters.value = list
  if (chapters.value.length) {
    await selectChapter(chapters.value[0].id)
  } else {
    currentChapterId.value = null
    nodes.value = []
    edges.value = []
  }
}

const selectChapter = async (chapterId) => {
  nodes.value = []
  edges.value = []
  currentChapterId.value = chapterId
  selectedNodeId.value = null
  integrityReport.value = null
  const g = await chapterApi.getGraph(chapterId)
  if (currentChapterId.value !== chapterId) return
  nodes.value = g.nodes || []
  edges.value = g.edges || []
  if (nodes.value.length) selectedNodeId.value = nodes.value[0].id
}

function askDeleteProject() {
  if (!currentProject.value || deletingProject.value) return
  const { id, name, code } = currentProject.value
  deleteTarget.value = { id, name, code }
  deleteVisible.value = true
}

async function confirmDeleteProject() {
  const target = deleteTarget.value
  if (deletingProject.value || !deleteVisible.value || !target || target.id !== currentProjectId.value) return
  deletingProject.value = true
  try {
    await projectApi.remove(target.id, true)
  } catch (error) {
    ElMessage.error(error.message || '删除失败，请重试')
    deletingProject.value = false
    return
  }
  deleteVisible.value = false
  projects.value = projects.value.filter(p => p.id !== target.id)
  currentProjectId.value = projects.value[0]?.id ?? null
  ElMessage.success('已删除项目「' + target.name + '」')
  try {
    await onProjectChange()
  } catch {
    ElMessage.warning('项目已删除，加载其他项目失败，请刷新页面')
  } finally {
    deletingProject.value = false
  }
}

const submitProject = async () => {
  if (!projectForm.name || !projectForm.code) return ElMessage.warning('请填写项目名称与代号')
  const created = await projectApi.create({ ...projectForm })
  projectDialogVisible.value = false
  projectForm.name = ''
  projectForm.code = ''
  projectForm.description = ''
  await loadProjects()
  currentProjectId.value = created.id
  await onProjectChange()
  ElMessage.success('项目创建成功')
}

const submitChapter = async () => {
  if (!chapterForm.chapterCode || !chapterForm.title) return ElMessage.warning('请填写章节编号与标题')
  const created = await chapterApi.create({ ...chapterForm, projectId: currentProjectId.value })
  chapterDialogVisible.value = false
  chapterForm.chapterCode = ''
  chapterForm.title = ''
  chapterForm.summary = ''
  chapters.value = await chapterApi.list(currentProjectId.value)
  await selectChapter(created.id)
  ElMessage.success('章节创建成功')
}

const createNewNode = async () => {
  const num = nodes.value.length + 1
  const prefix = currentChapter.value?.chapterCode || 'N'
  const nodeKey = nextNodeKey(nodes.value, prefix)
  const maxX = nodes.value.reduce((m, n) => Math.max(m, n.posX), 60)
  const chapterId = currentChapterId.value, binding = currentBinding.value
  const created = await graphApi.createNode({
    chapterId: currentChapterId.value,
    nodeKey,
    nodeType: nodes.value.length === 0 ? 'START' : 'DIALOGUE',
    speaker: characters.value[0]?.name || '旁白',
    emotion: 'normal',
    content: '请输入新的剧情台词内容……',
    posX: Math.min(maxX + 60, 1200),
    posY: 160 + (num % 3) * 80
  })
  scheduleAutoWriteback(binding)
  if (chapterId !== currentChapterId.value) return
  integrityReport.value = null
  nodes.value.push(created)
  selectedNodeId.value = created.id
  ElMessage.success(`已新增节点 ${created.nodeKey}`)
}

const onSaveNode = async (payload) => {
  const chapterId = currentChapterId.value, binding = currentBinding.value
  const updated = await graphApi.updateNode(payload.id, payload)
  scheduleAutoWriteback(binding)
  if (chapterId !== currentChapterId.value) return
  const idx = nodes.value.findIndex((n) => n.id === updated.id)
  integrityReport.value = null
  if (idx >= 0) nodes.value[idx] = updated
  ElMessage.success('节点已保存')
}

const onDeleteNode = async (id) => {
  const chapterId = currentChapterId.value, binding = currentBinding.value
  if (!await confirmChange('删除节点将同时删除所有关联连线，确认继续吗？')) return
  await graphApi.deleteNode(id)
  scheduleAutoWriteback(binding)
  if (chapterId !== currentChapterId.value) return
  integrityReport.value = null
  nodes.value = nodes.value.filter((n) => n.id !== id)
  edges.value = edges.value.filter((e) => e.sourceNodeId !== id && e.targetNodeId !== id)
  if (selectedNodeId.value === id) selectedNodeId.value = null
  ElMessage.success('节点已删除')
}

const onMoveNode = async ({ id, posX, posY }) => {
  await graphApi.updatePosition(id, posX, posY)
}

const onCreateEdge = async (payload) => {
  const chapterId = currentChapterId.value, binding = currentBinding.value
  const opt = (payload.optionText || '').trim()
  const duplicated = edges.value.some((e) =>
    e.sourceNodeId === payload.sourceNodeId
    && e.targetNodeId === payload.targetNodeId
    && (e.optionText || '').trim() === opt
  )
  if (duplicated) {
    ElMessage.info('该连线已存在')
    return
  }
  const created = await graphApi.createEdge({ ...payload, chapterId: currentChapterId.value })
  if (chapterId !== currentChapterId.value) {
    scheduleAutoWriteback(binding)
    return
  }
  edges.value.push(created)

  // 智能联动：从结束节点往外连线时，自动将原结束节点转为对话节点，并将末端新对话节点设为结束节点
  let autoShiftedEnd = false
  const srcNode = nodes.value.find((n) => n.id === payload.sourceNodeId)
  const tgtNode = nodes.value.find((n) => n.id === payload.targetNodeId)
  if (srcNode && srcNode.nodeType === 'END') {
    const updatedSrc = await graphApi.updateNode(srcNode.id, { ...srcNode, nodeType: 'DIALOGUE' })
    Object.assign(srcNode, updatedSrc)
    autoShiftedEnd = true
    const targetHasOutgoing = edges.value.some((e) => e.sourceNodeId === tgtNode?.id)
    if (tgtNode && tgtNode.nodeType === 'DIALOGUE' && !targetHasOutgoing) {
      const updatedTgt = await graphApi.updateNode(tgtNode.id, { ...tgtNode, nodeType: 'END' })
      Object.assign(tgtNode, updatedTgt)
    }
  }

  scheduleAutoWriteback(binding)
  integrityReport.value = null
  ElMessage.success(autoShiftedEnd ? '连线已创建，并已自动顺延结束节点' : '分支连线已创建')
}

const onUpdateEdge = async (edge, patch) => {
  const chapterId = currentChapterId.value, binding = currentBinding.value
  const saved = await graphApi.updateEdge(edge.id, patch)
  scheduleAutoWriteback(binding)
  if (chapterId !== currentChapterId.value) return
  for (const key of Object.keys(patch)) edge[key] = saved[key]
  if ('targetNodeId' in patch) edge.targetNodeKey = saved.targetNodeKey
  integrityReport.value = null
  ElMessage.success('连线已保存')
}

const onDeleteEdge = async (id) => {
  const chapterId = currentChapterId.value, binding = currentBinding.value
  await graphApi.deleteEdge(id)
  scheduleAutoWriteback(binding)
  if (chapterId !== currentChapterId.value) return
  integrityReport.value = null
  edges.value = edges.value.filter((e) => e.id !== id)
  ElMessage.success('连线已删除')
}

const confirmChange = message => ElMessageBox.confirm(message, '确认操作', {
  confirmButtonText: '确定', cancelButtonText: '取消', type: 'warning'
}).then(() => true, () => false)

const canvas = ref(null)
const arranging = ref(false)
const autoLayout = async () => {
  if (arranging.value) return
  const chapter = currentChapterId.value
  const current = nodes.value
  const positions = layoutGraph(current, edges.value)
  arranging.value = true
  try {
    await graphApi.saveLayout(chapter, positions)
    if (nodes.value !== current || chapter !== currentChapterId.value) return
    const byId = new Map(current.map(n => [n.id, n]))
    for (const p of positions) Object.assign(byId.get(p.id), p)
    await nextTick()
    canvas.value?.resetView()
    ElMessage.success('排版已保存')
  } finally {
    arranging.value = false
  }
}

const runIntegrityCheck = async () => {
  const result = await chapterApi.integrityCheck(currentChapterId.value)
  if (result.chapterId !== currentChapterId.value) return
  integrityReport.value = result
  integrityDrawerVisible.value = true
}

const focusNode = (nodeId) => {
  if (!nodeId) return
  selectedNodeId.value = nodeId
  auditDialogVisible.value = false
  integrityDrawerVisible.value = false
}

const openExportDialog = async (fmt) => {
  if (typeof fmt === 'string') exportFormat.value = fmt
  const res = await chapterApi.exportData(currentChapterId.value, exportFormat.value)
  exportContent.value = res.content
  exportFilename.value = res.filename
  exportDialogVisible.value = true
}

const downloadExportFile = () => {
  const blob = new Blob([exportContent.value], { type: 'text/plain;charset=utf-8' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = exportFilename.value
  a.click()
  URL.revokeObjectURL(url)
}

const openAuditDialog = async () => {
  const report = await chapterApi.auditText(currentChapterId.value, 60)
  if (report.chapterId !== currentChapterId.value) return
  auditReport.value = report
  auditDialogVisible.value = true
}

const openVersionDrawer = async () => {
  versions.value = await chapterApi.listVersions(currentChapterId.value)
  versionDrawerVisible.value = true
}

const saveSnapshot = async () => {
  if (!versionForm.commitMessage) return ElMessage.warning('请填写变更说明')
  await chapterApi.createVersion(currentChapterId.value, { ...versionForm })
  versionForm.versionTag = ''
  versionForm.commitMessage = ''
  versions.value = await chapterApi.listVersions(currentChapterId.value)
  chapters.value = await chapterApi.list(currentProjectId.value)
  ElMessage.success('版本快照已保存')
}

const rollbackTo = async (versionId) => {
  if (!await confirmChange('恢复快照将替换当前章节的全部节点和连线，确认继续吗？')) return
  await chapterApi.rollbackVersion(currentChapterId.value, versionId)
  await selectChapter(currentChapterId.value)
  versionDrawerVisible.value = false
  ElMessage.success('已成功回滚至所选历史版本')
}

onMounted(loadProjects)
</script>

<style scoped>
.delete-project { margin-top: 12px; width: 100%; height: 30px; font-size: 13px; }
.delete-question { color: #1f2937; font-weight: 600; font-size: 15px; }
.delete-target { margin: 12px 0; background: #fff1f2; color: #b42332; padding: 10px 12px; border-radius: 6px; overflow-wrap: anywhere; }
.delete-detail { color: #596579; line-height: 1.65; }
.project-desc {
  margin-top: 8px;
  font-size: 12px;
  color: #64748b;
  line-height: 1.5;
}

.stat-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 8px;
  margin-bottom: 10px;
}

.stat-box {
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  padding: 10px;
  text-align: center;
}
.stat-box.error {
  background: #fef2f2;
  border-color: #fecaca;
  color: #dc2626;
}
.stat-box.warn {
  background: #fffbeb;
  border-color: #fde68a;
  color: #d97706;
}
.stat-val {
  font-size: 20px;
  font-weight: 700;
}
.stat-lbl {
  font-size: 11.5px;
  color: #64748b;
  margin-top: 2px;
}

.pass-line {
  font-size: 12.5px;
  color: #16a34a;
  background: #f0fdf4;
  padding: 6px 10px;
  border-radius: 6px;
}

.issue-card {
  font-size: 12.5px;
  padding: 8px 10px;
  border-radius: 6px;
  margin-bottom: 6px;
  cursor: pointer;
}
.issue-card.error {
  background: #fef2f2;
  border-left: 3px solid #ef4444;
  color: #991b1b;
}
.issue-card.warn {
  background: #fffbeb;
  border-left: 3px solid #f59e0b;
  color: #92400e;
}

.category-group {
  margin-bottom: 8px;
}

.category-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 5px 8px;
  background: #f1f5f9;
  border-radius: 6px;
  font-size: 12px;
  font-weight: 600;
  color: #334155;
  cursor: pointer;
  user-select: none;
  margin-bottom: 4px;
}

.category-header:hover {
  background: #e2e8f0;
}

.category-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.category-actions {
  display: inline-flex;
  gap: 4px;
  flex-shrink: 0;
}
</style>
