import { useEffect, useRef, useState } from "react";
import {
  Button,
  Dialog,
  Modal,
  ModalBody,
  ModalFooter,
  ModalHeader,
  ModalTitle,
  RadioGroup,
} from "glisse";

export function DisclaimerModal({ data, onAccept, onReject }) {
  return (
    <Modal open={Boolean(data)} dismissible={false} size="md">
      <ModalHeader>
        <ModalTitle>{data?.title || "使用前必读 · 免责声明"}</ModalTitle>
      </ModalHeader>
      <ModalBody>
        <div className="disclaimer-text">{data?.text || ""}</div>
      </ModalBody>
      <ModalFooter>
        <Button onClick={onReject}>拒绝并退出</Button>
        <Button variant="filled" onClick={onAccept}>
          同意并继续
        </Button>
      </ModalFooter>
    </Modal>
  );
}

export function AccountPicker({ accounts, onChoose, onCancel }) {
  const [selected, setSelected] = useState("");
  useEffect(() => {
    if (accounts && accounts.length) setSelected(String(accounts[0].id));
  }, [accounts]);
  const items = (accounts || []).map((item) => ({
    value: String(item.id),
    label: `${item.grade || ""} ${item.name || ""} · ${item.class_name || "账号"} ${item.id || ""}`.trim(),
  }));
  return (
    <Dialog
      open={Boolean(accounts && accounts.length)}
      onOpenChange={(open) => {
        if (!open) onCancel();
      }}
      title="选择要使用的账号"
      description="这个手机号下有多个年级/班级，请选择当前要使用的 E 卡。"
      actions={
        <>
          <Button onClick={onCancel}>取消</Button>
          <Button
            variant="filled"
            onClick={() => selected && onChoose(selected)}
          >
            使用这个账号
          </Button>
        </>
      }
    >
      <RadioGroup
        aria-label="账号"
        items={items}
        value={selected}
        onValueChange={setSelected}
      />
    </Dialog>
  );
}

export function AnswerPicker({ request, onChoose }) {
  const [selected, setSelected] = useState("0");
  const settled = useRef(false);
  useEffect(() => {
    if (request) {
      setSelected("0");
      settled.current = false;
    }
  }, [request]);
  const settle = (index) => {
    if (settled.current) return;
    settled.current = true;
    onChoose(index);
  };
  const options = (request && request.options) || [];
  const items = options.map((text, index) => ({
    value: String(index),
    label: `示例答案 ${index + 1} / ${options.length}\n${text}`,
  }));
  return (
    <Dialog
      open={Boolean(request)}
      onOpenChange={(open) => {
        if (!open) settle(0);
      }}
      title="选择要朗读的示例答案"
      description={request?.label || ""}
      actions={
        <>
          <Button onClick={() => settle(0)}>用第一个</Button>
          <Button
            variant="filled"
            onClick={() => settle(Number(selected) || 0)}
          >
            朗读这个
          </Button>
        </>
      }
    >
      <RadioGroup
        aria-label="示例答案"
        items={items}
        value={selected}
        onValueChange={setSelected}
      />
    </Dialog>
  );
}

export function ConfirmDialog({ data, onCancel, onConfirm }) {
  return (
    <Dialog
      open={Boolean(data)}
      onOpenChange={(open) => {
        if (!open) onCancel();
      }}
      title={data?.title || "确认"}
      description={data?.description || ""}
      actions={
        <>
          <Button onClick={onCancel}>{data?.cancelLabel || "取消"}</Button>
          <Button
            variant="filled"
            destructive={Boolean(data?.destructive)}
            onClick={onConfirm}
          >
            {data?.confirmLabel || "继续"}
          </Button>
        </>
      }
    />
  );
}
