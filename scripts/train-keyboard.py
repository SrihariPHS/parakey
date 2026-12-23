"""Run from repo root with Python 3.12, torch 2.16 and numpy 2.5.
Input: same Tatoeba English CC0 file as build-phrases.py. No user data.
"""
import bz2
import collections
import random
import re
import struct
import sys
from pathlib import Path

import torch
from torch import nn

torch.set_num_threads(4)
torch.manual_seed(73)
raw = Path("app/src/main/res/raw")
allowed = set((raw / "words.txt").read_text().lower().split()) | {"a", "i"}
allowed -= {"tom", "mary", "john", "fuck", "shit"}
with bz2.open(sys.argv[1], "rt") as data:
    sentences = sorted({line.split("\t")[2].lower().replace("’", "'") for line in data})
random.Random(73).shuffle(sentences)
rows = [re.findall("[a-z]+(?:'[a-z]+)?", text) for text in sentences]
valid, train = rows[:2000], rows[2000:]
counts = collections.Counter(w for row in train for w in row if w in allowed)
words = ["<pad>", "<unk>"] + [w for w, n in counts.most_common(3070)]
ids = {w:i for i,w in enumerate(words)}

def examples(rows):
    events = []
    for row in rows:
        context = [0]*4
        for word in row:
            idx = ids.get(word, 1)
            if context[-1] and idx > 1:
                events.append(context + [idx])
            context = context[1:] + [idx]
    return torch.tensor(events)

x, v = examples(train), examples(valid)
net = nn.Sequential(nn.Embedding(len(words), 32), nn.Flatten(), nn.Dropout(.18), nn.Linear(128, 64),
                    nn.Tanh(), nn.Linear(64, len(words)))
opt = torch.optim.AdamW(net.parameters(), lr=.009)
loss = nn.CrossEntropyLoss()

@torch.no_grad()
def evaluate():
    correct = sum((net(b[:,:4]).topk(3).indices == b[:,4:]).any(1).sum().item() for b in v.split(512))
    return correct / len(v)

print("training and held out in-vocabulary targets",len(x),len(v))
print("frequency-only top 3", (v[:,4] <= 4).float().mean().item())
best = 0
for epoch in range(15):
    for b in x[torch.randperm(len(x))].split(1024):
        opt.zero_grad()
        loss(net(b[:,:4]), b[:,4]).backward()
        opt.step()
    net.eval()
    score = evaluate()
    net.train()
    print(epoch,score)
    if score > best:
        best = score
        state = {k:t.detach().clone() for k,t in net.state_dict().items()}
net.eval()
net.load_state_dict(state)
with (raw / "nextword.bin").open("wb") as out, torch.no_grad():
    out.write(b"PK02")
    for word in words:
        out.write(word.encode()+b"\n")
    for p in net.parameters():
        scale = p.abs().max().item()/127
        q = (p / scale).round().clamp(-127,127).to(torch.int8)
        out.write(struct.pack(">f",scale))
        out.write(q.numpy().tobytes())
        p.copy_(q.float()*scale)
print("quantised top 3",evaluate())
