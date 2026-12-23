-- RN-056: o relay publica depois; o contexto do trace e a correlacao precisam ficar no registro
ALTER TABLE outbox_events ADD COLUMN trace_parent VARCHAR(55);
ALTER TABLE outbox_events ADD COLUMN correlation_id VARCHAR(100);
