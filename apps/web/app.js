"use strict";

const byId = (id) => document.getElementById(id);
const nodeNames = {
  guard: "安全检查",
  retrieve: "政策检索",
  answer: "答案生成",
  review: "人工复核",
};

let accessToken = "";
let currentThreadId = "";
let activeController = null;
let receivedDone = false;
let currentRoles = [];
const approvalReasonInputs = new Map();
let refundDraftKey = "";
let refundRequestId = "";
let lastGuardedRefund = null;

/** 将后端状态码转换为中文提示，不向用户展示上游内部异常。 */
async function publicError(response) {
  let code = "";
  try {
    const body = await response.json();
    code = typeof body.code === "string" ? body.code : "";
  } catch (_) {
    // 非 JSON 错误同样按公开状态码处理，避免把内部响应插入页面。
  }
  if (response.status === 401) return new Error("登录已失效，请退出后重新登录。");
  if (response.status === 403) return new Error("当前角色没有执行此操作的权限。");
  if (code === "INVALID_CREDENTIALS") return new Error("用户名或密码错误。");
  if (code === "ORDER_NOT_FOUND") return new Error("未找到订单，请检查订单号。");
  if (code === "APPROVAL_TICKET_NOT_FOUND") return new Error("审批工单不存在，请刷新列表。");
  if (code === "APPROVAL_STATE_CONFLICT") return new Error("工单已被处理或状态冲突，请刷新列表。");
  if (code === "AGENT_CHECKPOINT_NOT_FOUND") return new Error("找不到可恢复的会话，请重新提问。");
  if (response.status === 400) return new Error("请求内容不符合要求，请检查后重试。");
  return new Error("服务暂时不可用，请稍后重试。");
}

/** 构造仅存在于内存中的 Bearer 请求头。 */
function authorizedHeaders() {
  return {
    "Authorization": `Bearer ${accessToken}`,
    "Content-Type": "application/json",
  };
}

/** 调用普通 Java JSON API，并统一检查 HTTP 错误。 */
async function requestJson(path, options, authenticated = true) {
  const headers = authenticated ? authorizedHeaders() : { "Content-Type": "application/json" };
  const response = await fetch(path, { ...options, headers });
  if (!response.ok) throw await publicError(response);
  return response.json();
}

/** 在事件列表中追加公开节点名称，不展示 LangGraph 内部对象。 */
function appendEvent(text) {
  const item = document.createElement("li");
  item.textContent = text;
  byId("event-list").append(item);
}

/** 使用 textContent 渲染政策片段，避免模型或检索文本形成 HTML 注入。 */
function renderEvidence(chunks) {
  const list = byId("evidence-list");
  list.replaceChildren();
  for (const chunk of chunks || []) {
    const item = document.createElement("li");
    const title = document.createElement("strong");
    const content = document.createElement("div");
    title.textContent = `${chunk.policyCode || "UNKNOWN"} v${chunk.policyVersion || "?"} · ${chunk.title || "政策片段"}`;
    content.textContent = chunk.content || "";
    item.append(title, content);
    list.append(item);
  }
  byId("evidence-panel").hidden = list.children.length === 0;
}

/** 展示最终 done 响应，并决定是否需要人工恢复。 */
function renderDone(data) {
  receivedDone = true;
  byId("status-badge").textContent = data.status || "UNKNOWN";
  byId("answer").textContent = data.answer || "本次流程未返回答案。";
  byId("answer-panel").hidden = false;
  renderEvidence(data.chunks);
  byId("review-panel").hidden = !data.resumeRequired;
  byId("review-reason").textContent = data.resumeRequired
    ? `状态：${data.status}；原因码：${data.reasonCode}。不会自动执行退款。`
    : "";
  appendEvent(data.resumeRequired ? "流程已暂停，等待人工选择" : "流程已完成");
  setConversationBusy(false);
}

/** 处理一个 SSE 事件块；error 事件必须终止成功流程。 */
function handleStreamEvent(eventName, payload) {
  if (eventName === "node") {
    appendEvent(`已完成：${nodeNames[payload.node] || payload.node || "未知节点"}`);
    return;
  }
  if (eventName === "done") {
    renderDone(payload.data);
    return;
  }
  if (eventName === "error") {
    throw new Error("Agent 流已中断，请稍后重试；本次没有成功完成。");
  }
}

/** 逐块解析 fetch ReadableStream，兼容 TCP 拆包和 CRLF，不使用仅支持 GET 的 EventSource。 */
async function consumeSse(response) {
  if (!response.body) throw new Error("当前浏览器不支持流式响应。");
  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = "";

  const drainBlocks = () => {
    let boundary = buffer.match(/\r?\n\r?\n/);
    while (boundary) {
      const block = buffer.slice(0, boundary.index);
      buffer = buffer.slice(boundary.index + boundary[0].length);
      let eventName = "message";
      const dataLines = [];
      for (const line of block.split(/\r?\n/)) {
        if (line.startsWith("event:")) eventName = line.slice(6).trim();
        if (line.startsWith("data:")) dataLines.push(line.slice(5).trim());
      }
      if (dataLines.length > 0) handleStreamEvent(eventName, JSON.parse(dataLines.join("\n")));
      boundary = buffer.match(/\r?\n\r?\n/);
    }
  };

  while (true) {
    const { value, done } = await reader.read();
    buffer += decoder.decode(value || new Uint8Array(), { stream: !done });
    drainBlocks();
    if (done) break;
  }
  if (!receivedDone) throw new Error("流已结束，但没有收到最终 done 状态。");
}

/** 控制流式期间的按钮，防止同一会话被并发重复提交。 */
function setConversationBusy(busy) {
  byId("send-button").disabled = busy;
  byId("retry-button").disabled = busy;
  byId("stop-button").disabled = busy;
}

/** 发起新的只读查询，并消费 Java 网关的节点级 SSE。 */
async function startQuery(query) {
  currentThreadId = crypto.randomUUID();
  receivedDone = false;
  activeController = new AbortController();
  byId("conversation").hidden = false;
  byId("event-list").replaceChildren();
  byId("answer-panel").hidden = true;
  byId("review-panel").hidden = true;
  byId("stream-message").textContent = "";
  byId("status-badge").textContent = "执行中";
  byId("review-query").value = query;
  setConversationBusy(true);

  try {
    const response = await fetch("/api/agent/stream", {
      method: "POST",
      headers: authorizedHeaders(),
      body: JSON.stringify({ query, threadId: currentThreadId, topK: 3 }),
      signal: activeController.signal,
    });
    if (!response.ok) throw await publicError(response);
    await consumeSse(response);
  } catch (error) {
    if (error.name !== "AbortError") {
      byId("status-badge").textContent = "未完成";
      byId("stream-message").textContent = error.message || "请求失败，请稍后重试。";
    }
  } finally {
    setConversationBusy(false);
    activeController = null;
  }
}

/** 使用同一 threadId 发送 RETRY 或 STOP，不重新创建 LangGraph 会话。 */
async function resume(action) {
  const query = byId("review-query").value.trim();
  if (action === "RETRY" && !query) {
    byId("stream-message").textContent = "重试前请输入新的政策问题。";
    return;
  }
  receivedDone = false;
  setConversationBusy(true);
  byId("stream-message").textContent = "";
  try {
    const data = await requestJson(`/api/agent/threads/${encodeURIComponent(currentThreadId)}/resume`, {
      method: "POST",
      body: JSON.stringify(action === "RETRY" ? { action, query } : { action }),
    });
    appendEvent(action === "RETRY" ? "人工选择重试" : "人工选择停止");
    renderDone(data);
  } catch (error) {
    byId("stream-message").textContent = error.message || "恢复失败，请稍后重试。";
  } finally {
    setConversationBusy(false);
  }
}

/** 在工作台页签之间切换，避免多个表单同时展示。 */
function switchWorkspaceView(view) {
  if (["approvals", "refund", "trace"].includes(view) && !currentRoles.some((role) => ["ADMIN", "APPROVER"].includes(role))) view = "agent";
  byId("agent-view").hidden = view !== "agent";
  byId("orders-view").hidden = view !== "orders";
  byId("approvals-view").hidden = view !== "approvals";
  byId("refund-view").hidden = view !== "refund";
  byId("trace-view").hidden = view !== "trace";
  document.querySelectorAll(".nav-button").forEach((button) => {
    button.classList.toggle("active", button.dataset.view === view);
  });
}

/** 将后端 ISO 时间转换为本地中文时间，空值不作为有效时间展示。 */
function formatDateTime(value) {
  if (!value) return "—";
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString("zh-CN", { hour12: false });
}

/** 渲染退款记录，所有后端文本都通过 textContent 写入表格。 */
function renderRefunds(data) {
  const list = byId("refund-list");
  list.replaceChildren();
  if (!data.refunds || data.refunds.length === 0) {
    const row = document.createElement("tr");
    const cell = document.createElement("td");
    cell.colSpan = 6;
    cell.textContent = "暂无退款记录";
    row.append(cell);
    list.append(row);
    return;
  }
  for (const refund of data.refunds) {
    const row = document.createElement("tr");
    const values = [
      refund.refundNo,
      `${refund.amount} ${data.currency}`,
      refund.status,
      refund.reason,
      refund.decisionSource || "—",
      formatDateTime(refund.updatedAt),
    ];
    for (const value of values) {
      const cell = document.createElement("td");
      cell.textContent = value ?? "—";
      row.append(cell);
    }
    list.append(row);
  }
}

/** Fast Path：先查订单，再查退款进度；两个请求都只访问 Java GET API。 */
async function queryOrder() {
  const orderNo = byId("order-no").value.trim();
  if (!orderNo) return;
  byId("order-query-button").disabled = true;
  byId("order-query-message").textContent = "正在查询…";
  byId("order-result").hidden = true;
  try {
    const order = await requestJson(`/api/orders/${encodeURIComponent(orderNo)}`, { method: "GET" });
    const refundData = await requestJson(`/api/orders/${encodeURIComponent(orderNo)}/refunds`, { method: "GET" });
    byId("order-number").textContent = order.orderNo;
    byId("order-item").textContent = order.itemSummary;
    byId("order-amount").textContent = `${order.totalAmount} ${order.currency}`;
    byId("ordered-at").textContent = formatDateTime(order.orderedAt);
    byId("order-status").textContent = order.status;
    renderRefunds(refundData);
    byId("order-result").hidden = false;
    byId("order-query-message").textContent = "";
  } catch (error) {
    byId("order-query-message").textContent = error.message || "订单查询失败，请稍后重试。";
  } finally {
    byId("order-query-button").disabled = false;
  }
}

/** 按状态加载真实审批工单，前端不接受或提交审批人字段。 */
async function loadApprovals(completionMessage = "") {
  byId("approval-refresh-button").disabled = true;
  byId("approval-message").textContent = "正在加载…";
  try {
    const status = byId("approval-status-filter").value;
    const tickets = await requestJson(`/api/approval-tickets?status=${encodeURIComponent(status)}`, { method: "GET" });
    renderApprovalTickets(tickets);
    byId("approval-message").textContent = completionMessage || (tickets.length === 0 ? "当前状态下没有工单。" : "");
  } catch (error) {
    byId("approval-list").replaceChildren();
    byId("approval-message").textContent = error.message || "工单加载失败。";
  } finally {
    byId("approval-refresh-button").disabled = false;
  }
}

/** 给工单卡片添加一个只读字段。 */
function appendTicketField(container, label, value) {
  const item = document.createElement("div");
  item.textContent = `${label}：${value ?? "—"}`;
  container.append(item);
}

/** 使用 DOM API 渲染工单，JSON 复核上下文也仅作为文本展示。 */
function renderApprovalTickets(tickets) {
  const list = byId("approval-list");
  list.replaceChildren();
  approvalReasonInputs.clear();
  for (const ticket of tickets) {
    const card = document.createElement("article");
    card.className = "ticket-card";
    card.dataset.ticketNo = ticket.ticketNo;
    const heading = document.createElement("div");
    heading.className = "section-heading";
    const title = document.createElement("h3");
    title.textContent = ticket.ticketNo;
    const badge = document.createElement("span");
    badge.className = "status-badge";
    badge.textContent = ticket.status;
    heading.append(title, badge);
    card.append(heading);

    const meta = document.createElement("div");
    meta.className = "ticket-meta";
    appendTicketField(meta, "订单号", ticket.orderNo || "无关联订单");
    appendTicketField(meta, "退款单号", ticket.refundNo || "无关联退款");
    appendTicketField(meta, "金额", ticket.amount == null ? "—" : `${ticket.amount} CNY`);
    appendTicketField(meta, "退款状态", ticket.refundStatus || "—");
    appendTicketField(meta, "创建时间", formatDateTime(ticket.createdAt));
    appendTicketField(meta, "审批人", ticket.approverUsername || "—");
    appendTicketField(meta, "审批理由", ticket.decisionReason || "—");
    card.append(meta);

    const details = document.createElement("details");
    const summary = document.createElement("summary");
    summary.textContent = "查看复核上下文";
    const payload = document.createElement("pre");
    try {
      const raw = ticket.proposedPayload;
      payload.textContent = JSON.stringify(typeof raw === "string" ? JSON.parse(raw) : raw, null, 2);
    } catch (_) {
      payload.textContent = String(ticket.proposedPayload || "—");
    }
    details.append(summary, payload);
    card.append(details);

    if (ticket.status === "PENDING") {
      const label = document.createElement("label");
      label.textContent = "审批理由（必填）";
      const reason = document.createElement("textarea");
      reason.rows = 2;
      reason.maxLength = 1000;
      reason.placeholder = "例如：已核对订单与政策，确认处理";
      approvalReasonInputs.set(ticket.ticketNo, reason);
      const actions = document.createElement("div");
      actions.className = "ticket-actions";
      const approve = document.createElement("button");
      approve.dataset.decision = "APPROVE";
      approve.textContent = "通过";
      approve.addEventListener("click", () => decideTicket(ticket.ticketNo, "APPROVE"));
      const reject = document.createElement("button");
      reject.className = "button-danger";
      reject.dataset.decision = "REJECT";
      reject.textContent = "拒绝";
      reject.addEventListener("click", () => decideTicket(ticket.ticketNo, "REJECT"));
      actions.append(approve, reject);
      card.append(label, reason, actions);
    }
    list.append(card);
  }
}

/** 将人工决定提交 Java 状态机，成功后刷新当前状态列表，避免展示过期工单。 */
async function decideTicket(ticketNo, decision) {
  const reason = approvalReasonInputs.get(ticketNo)?.value.trim();
  if (!reason) {
    byId("approval-message").textContent = "请先填写审批理由。";
    return;
  }
  const actionText = decision === "APPROVE" ? "通过" : "拒绝";
  if (!window.confirm(`确认${actionText}工单 ${ticketNo}？此操作会改变真实状态。`)) return;
  document.querySelectorAll("[data-decision]").forEach((button) => { button.disabled = true; });
  byId("approval-message").textContent = "正在提交审批…";
  try {
    const result = await requestJson(`/api/approval-tickets/${encodeURIComponent(ticketNo)}/decision`, {
      method: "POST",
      body: JSON.stringify({ decision, decisionReason: reason }),
    });
    await loadApprovals(`审批完成：${result.status}，审批人：${result.approverUsername}`);
  } catch (error) {
    byId("approval-message").textContent = error.message || "审批提交失败。";
  } finally {
    document.querySelectorAll("[data-decision]").forEach((button) => { button.disabled = false; });
  }
}

/** 相同订单与原因复用 requestId，网络失败后重试也不会主动换号。 */
function updateRefundRequestId() {
  const key = `${byId("refund-order-no").value.trim()}\n${byId("refund-reason-code").value}`;
  if (key !== refundDraftKey) {
    refundDraftKey = key;
    refundRequestId = crypto.randomUUID();
  }
  byId("refund-request-id").value = refundRequestId;
}

/** 只展示 Java/Harness 真实返回，不把 REVIEW_REQUIRED 或 FAILED 伪装成退款成功。 */
function renderGuardedRefund(data) {
  lastGuardedRefund = data;
  byId("guarded-refund-result").hidden = false;
  byId("guarded-refund-status").textContent = data.status;
  byId("guarded-refund-decision").textContent = data.decision;
  byId("guarded-refund-reason").textContent = data.reasonCode;
  byId("guarded-refund-no").textContent = data.refund?.refundNo || "—";
  byId("guarded-refund-amount").textContent = data.refund?.amount == null ? "由 Java 裁决，未返回金额" : `${data.refund.amount} CNY`;
  byId("guarded-refund-ticket").textContent = data.approvalTicketNo || "—";
  byId("guarded-refund-attempts").textContent = data.attempts;
  byId("guarded-refund-trace").textContent = data.traceId;
  byId("guarded-refund-call").textContent = data.toolCallId || "—";
  byId("refund-open-approval").hidden = !data.approvalTicketNo;
  byId("guarded-refund-message").textContent = data.status === "REVIEW_REQUIRED"
    ? "已进入人工复核，未自动执行退款。"
    : data.status === "SUCCEEDED" ? "Java 已返回确定性处理结果。" : "本次申请未自动执行退款。";
}

/** 提交 ID-Only 请求，不构造 amount、eligible 或 refundableAmount 等模型结论字段。 */
async function submitGuardedRefund() {
  updateRefundRequestId();
  const request = {
    query: byId("refund-policy-query").value.trim(),
    orderNo: byId("refund-order-no").value.trim(),
    reasonCode: byId("refund-reason-code").value,
    requestId: refundRequestId,
    topK: 3,
  };
  byId("guarded-refund-button").disabled = true;
  byId("guarded-refund-result").hidden = true;
  byId("guarded-refund-message").textContent = "正在进行政策检索与 Harness 校验…";
  try {
    const result = await requestJson("/api/agent/guarded-refunds/apply", {
      method: "POST",
      body: JSON.stringify(request),
    });
    renderGuardedRefund(result);
  } catch (error) {
    byId("guarded-refund-message").textContent = error.message || "受控退款申请失败，请保留 requestId 后重试。";
  } finally {
    byId("guarded-refund-button").disabled = false;
  }
}

/** 用统一 DOM 行渲染追踪数据，列值始终通过 textContent 写入。 */
function fillTraceTable(listId, rows, columns, emptyMessage) {
  const list = byId(listId);
  list.replaceChildren();
  if (!rows || rows.length === 0) {
    const row = document.createElement("tr");
    const cell = document.createElement("td");
    cell.colSpan = columns.length;
    cell.textContent = emptyMessage;
    row.append(cell);
    list.append(row);
    return;
  }
  for (const data of rows) {
    const row = document.createElement("tr");
    for (const column of columns) {
      const cell = document.createElement("td");
      cell.textContent = column(data) ?? "—";
      row.append(cell);
    }
    list.append(row);
  }
}

/** 按精确 traceId 查询工具调用，不展示任何 payload。 */
async function loadToolCalls() {
  const traceId = byId("trace-id").value.trim();
  if (!traceId) return;
  byId("trace-query-button").disabled = true;
  byId("trace-query-message").textContent = "正在查询…";
  try {
    const calls = await requestJson(`/api/traces/tool-calls?traceId=${encodeURIComponent(traceId)}&limit=20`, { method: "GET" });
    fillTraceTable("tool-call-list", calls, [
      (call) => call.toolName,
      (call) => call.status,
      (call) => call.latencyMs,
      (call) => call.toolCallId,
      (call) => call.errorMessage || "—",
      (call) => formatDateTime(call.createdAt),
    ], "该 traceId 没有工具审计记录");
    byId("trace-query-message").textContent = `共 ${calls.length} 条工具调用`;
  } catch (error) {
    byId("tool-call-list").replaceChildren();
    byId("trace-query-message").textContent = error.message || "工具审计查询失败。";
  } finally {
    byId("trace-query-button").disabled = false;
  }
}

/** 查询 Outbox 及同一批事件的内部通知，按退款单号过滤或读取最近记录。 */
async function loadOutbox() {
  const aggregateId = byId("outbox-aggregate-id").value.trim();
  byId("outbox-query-button").disabled = true;
  byId("outbox-query-message").textContent = "正在查询…";
  try {
    const data = await requestJson(`/api/traces/outbox?aggregateId=${encodeURIComponent(aggregateId)}&limit=20`, { method: "GET" });
    fillTraceTable("outbox-event-list", data.events, [
      (event) => event.aggregateId,
      (event) => event.eventType,
      (event) => event.status,
      (event) => event.attempts,
      (event) => formatDateTime(event.createdAt),
      (event) => formatDateTime(event.deliveredAt),
      (event) => event.lastError || "—",
    ], "没有匹配的 Outbox 事件");
    fillTraceTable("notification-list", data.deliveries, [
      (delivery) => delivery.eventId,
      (delivery) => delivery.channel,
      (delivery) => delivery.title,
      (delivery) => formatDateTime(delivery.createdAt),
    ], "没有内部通知记录（Outbox 处理器可能未启用）");
    byId("outbox-query-message").textContent = `共 ${data.events.length} 个事件、${data.deliveries.length} 条内部通知`;
  } catch (error) {
    byId("outbox-event-list").replaceChildren();
    byId("notification-list").replaceChildren();
    byId("outbox-query-message").textContent = error.message || "Outbox 查询失败。";
  } finally {
    byId("outbox-query-button").disabled = false;
  }
}

byId("trace-query-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  await loadToolCalls();
});
byId("outbox-query-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  await loadOutbox();
});
byId("refund-open-trace").addEventListener("click", () => {
  if (!lastGuardedRefund) return;
  byId("trace-id").value = lastGuardedRefund.traceId;
  byId("outbox-aggregate-id").value = lastGuardedRefund.refund?.refundNo || "";
  switchWorkspaceView("trace");
  loadToolCalls();
  loadOutbox();
});
byId("guarded-refund-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  await submitGuardedRefund();
});
byId("refund-order-no").addEventListener("input", updateRefundRequestId);
byId("refund-reason-code").addEventListener("change", updateRefundRequestId);
byId("refund-open-approval").addEventListener("click", () => {
  byId("approval-status-filter").value = "PENDING";
  switchWorkspaceView("approvals");
  loadApprovals();
});
byId("approval-filter-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  await loadApprovals();
});
byId("approval-status-filter").addEventListener("change", () => loadApprovals());
document.querySelectorAll(".nav-button").forEach((button) => {
  button.addEventListener("click", () => {
    switchWorkspaceView(button.dataset.view);
    if (button.dataset.view === "approvals") loadApprovals();
    if (button.dataset.view === "refund") updateRefundRequestId();
    if (button.dataset.view === "trace") loadOutbox();
  });
});
byId("order-query-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  await queryOrder();
});
/** 登录成功后切换工作区；令牌只赋给内存变量，不写 localStorage/Cookie。 */
byId("login-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  byId("login-button").disabled = true;
  byId("login-message").textContent = "";
  try {
    const login = await requestJson("/api/auth/login", {
      method: "POST",
      body: JSON.stringify({ username: byId("username").value.trim(), password: byId("password").value }),
    }, false);
    accessToken = login.accessToken;
    currentRoles = login.roles;
    byId("current-user").textContent = `${login.displayName}（${login.roles.join("、")}）`;
    byId("login-panel").hidden = true;
    byId("workspace").hidden = false;
    switchWorkspaceView("agent");
    byId("approval-nav-button").hidden = !currentRoles.some((role) => ["ADMIN", "APPROVER"].includes(role));
    byId("refund-nav-button").hidden = byId("approval-nav-button").hidden;
    byId("trace-nav-button").hidden = byId("approval-nav-button").hidden;
    byId("password").value = "";
    byId("query").focus();
  } catch (error) {
    byId("login-message").textContent = error.message || "登录失败，请稍后重试。";
  } finally {
    byId("login-button").disabled = false;
  }
});

byId("query-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  const query = byId("query").value.trim();
  if (query) await startQuery(query);
});
byId("retry-button").addEventListener("click", () => resume("RETRY"));
byId("stop-button").addEventListener("click", () => resume("STOP"));
byId("logout-button").addEventListener("click", () => {
  if (activeController) activeController.abort();
  accessToken = "";
  currentThreadId = "";
  currentRoles = [];
  byId("workspace").hidden = true;
  byId("conversation").hidden = true;
  byId("event-list").replaceChildren();
  byId("evidence-list").replaceChildren();
  byId("answer").textContent = "";
  byId("query").value = "";
  byId("review-query").value = "";
  byId("order-no").value = "";
  byId("order-result").hidden = true;
  byId("refund-list").replaceChildren();
  byId("approval-list").replaceChildren();
  byId("approval-message").textContent = "";
  byId("guarded-refund-result").hidden = true;
  byId("guarded-refund-message").textContent = "";
  byId("trace-id").value = "";
  byId("outbox-aggregate-id").value = "";
  byId("tool-call-list").replaceChildren();
  byId("outbox-event-list").replaceChildren();
  byId("notification-list").replaceChildren();
  byId("refund-order-no").value = "";
  byId("refund-request-id").value = "";
  refundDraftKey = "";
  refundRequestId = "";
  lastGuardedRefund = null;
  byId("login-panel").hidden = false;
  byId("login-message").textContent = "已退出，内存中的令牌和旧会话内容已清除。";
});